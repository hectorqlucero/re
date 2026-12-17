(ns re.engine.schema
  "Static schema introspection from a project's SQLite migration files.

   The live-DB scaffold path in engine/scaffold.clj asks the JDBC driver for
   table/column metadata. This namespace mirrors that metadata by parsing the
   versioned migration DDL instead, so scaffolding keeps working offline (no
   reachable database) and derives the same canonical shape. Both sources are
   interchangeable: engine/scaffold.clj binds *schema-ctx* to
   (parse-migrations \".\") and the table/columns/FK/uniqueness lookups are
   served from here.

   Only depends on clojure.core / clojure.java.io / clojure.string so it can be
   loaded without any database driver."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(defn migration-files
  "Sorted SQLite up-migration files under resources/migrations."
  [project-dir]
  (let [dir (io/file project-dir "resources/migrations")]
    (when (.isDirectory dir)
      (->> (.listFiles dir)
           (filter #(.isFile %))
           (filter #(re-find #"\.sqlite\.up\.sql$" (.getName %)))
           (sort-by #(.getName %))
           vec))))

(defn- split-statements
  "Split a migration file into individual statements on ';' (line-aware)."
  [sql]
  (->> (str/split sql #";")
       (map str/trim)
       (remove str/blank?)))

(def ^:private create-table-re
  #"(?is)^CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?([A-Za-z_][\w]*)\s*\(([\s\S]*)\)\s*$")

(def ^:private column-re
  #"(?is)^([A-Za-z_][\w]*)\s+([A-Za-z_][\w]*(?:\([^)]*\))?)\s*(.*)$")

(def ^:private fk-re
  #"(?i)^\s*(?:CONSTRAINT\s+\S+\s+)?FOREIGN\s+KEY\s*\(\s*([A-Za-z_][\w]*)\s*\)\s*REFERENCES\s+([A-Za-z_][\w]*)\s*(?:\(\s*([A-Za-z_][\w]*)\s*\))?\s*([\s\S]*)$")

(defn- fk-actions
  "Parse the ON DELETE / ON UPDATE actions from the tail of a REFERENCES clause
   into {:on-delete <kw> :on-update <kw>}; keys appear only when written."
  [tail]
  (let [one (fn [kind]
              (when-let [[_ action] (re-find (re-pattern
                                                (str "(?i)\\bON\\s+" kind
                                                     "\\s+(CASCADE|RESTRICT|SET\\s+NULL|NO\\s+ACTION|SET\\s+DEFAULT)"))
                                               tail)]
                (-> action str/lower-case (str/replace " " "_") keyword)))]
    (cond-> {}
      (one "DELETE") (assoc :on-delete (one "DELETE"))
      (one "UPDATE") (assoc :on-update (one "UPDATE")))))

(defn- fk-map
  "Base FK map plus any ON DELETE/ON UPDATE actions parsed from the tail."
  [col parent ref-col tail]
  (merge {:column            (str/lower-case col)
          :references-table  (str/lower-case parent)
          :references-column (str/lower-case (or ref-col "id"))}
         (fk-actions (or tail ""))))

(def ^:private table-constraint-re
  #"(?i)^\s*(?:CONSTRAINT\s+\S+\s+)?(PRIMARY\s+KEY|UNIQUE)\s*\(\s*([^)]*)\s*\)")

(defn- type-parts
  "Split 'VARCHAR(255)' into ['VARCHAR' 255]."
  [type-str]
  (let [t (str/trim type-str)
        base (first (str/split t #"[(]"))]
    [base (when (re-find #"[(]" t)
            (Long/parseLong (or (second (re-find #"\((\d+)" t)) "0")))]))

(defn- parse-column-flags
  "Derive {:nullable :is_autoincrement :primary-key? :unique?} from the
   remainder of a column definition after its type."
  [column-name type-str rest-str]
  (let [[base-type size] (type-parts type-str)
        nullable? (re-find #"(?i)\bNOT\s+NULL\b" rest-str)
        autoinc? (re-find #"(?i)\bAUTOINCREMENT\b" rest-str)
        inline-pk (re-find #"(?i)\bPRIMARY\s+KEY\b" rest-str)
        inline-unique (re-find #"(?i)\bUNIQUE\b" rest-str)
        int-pk? (and (re-find #"(?i)\bint" base-type) inline-pk)]
    (cond->
     {:type_name base-type
      :column_name column-name
      :column_size size
      :nullable (if nullable? 0 1)
      :is_autoincrement "NO"
      :primary-key? (boolean inline-pk)
      :unique? (boolean (and (not inline-pk) inline-unique))}
      (or autoinc? int-pk?)
      (assoc :is_autoincrement "YES"))))

(defn parse-create-table
  "Parse one CREATE TABLE statement into
   {:table str :columns [...] :foreign-keys [...] :primary-keys [cols] :unique-keys [[cols]..]}.
   Columns are shaped like the JDBC metadata used by engine/scaffold.clj
   (:column_name :type_name :column_size :nullable :is_autoincrement)."
  [stmt]
  (when-let [m (re-find create-table-re stmt)]
    (let [table-name (nth m 1)
          body (nth m 2)
          cols (atom [])
          fks (atom [])
          pks (atom [])
          uniques (atom [])
          lines (if (str/includes? body "\n")
                  (str/split-lines body)
                  (str/split body #","))]
      (doseq [line lines
              :let [t (str/trim line)]
              :when (and (seq t) (not (str/starts-with? t "--")))]
        (cond
          (re-find fk-re t)
          (let [fm (re-find fk-re t)]
            (swap! fks conj (fk-map (nth fm 1) (nth fm 2) (nth fm 3) (nth fm 4))))

          (re-find table-constraint-re t)
          (let [cm (re-find table-constraint-re t)
                kind (str/lower-case (nth cm 1))
                cols-list (->> (str/split (nth cm 2) #",")
                               (map (comp str/trim str/lower-case))
                               (remove str/blank?))]
            (case kind
              "primary key" (swap! pks conj (vec cols-list))
              "unique" (swap! uniques conj (vec cols-list))
              nil))

          (re-find column-re t)
          (let [cm (re-find column-re t)
                column-name (nth cm 1)
                column-type (nth cm 2)
                rest-str (nth cm 3)
                base-flags (parse-column-flags column-name column-type rest-str)
                inline-pk (:primary-key? base-flags)
                inline-unique (:unique? base-flags)
                inline-fk (re-find #"(?i)REFERENCES\s+([A-Za-z_][\w]*)\s*(?:\(\s*([A-Za-z_][\w]*)\s*\))?\s*([\s\S]*)" rest-str)]
            (swap! cols conj base-flags)
            (when inline-pk (swap! pks conj [column-name]))
            (when inline-unique (swap! uniques conj [column-name]))
            (when inline-fk
              (swap! fks conj (fk-map column-name (nth inline-fk 1) (nth inline-fk 2) (nth inline-fk 3)))))
          :else nil))
      {:table table-name
       :columns (vec @cols)
       :foreign-keys (vec @fks)
       :primary-keys (vec @pks)
       :unique-keys (vec @uniques)})))

(defn parse-migrations
  "Parse all migration DDL into {:tables {table-name {...}}} where each table
   value is a parse-create-table result. Returns {:tables {}} when there are no
   migration files or none parse."
  [project-dir]
  (let [tables (->> (migration-files project-dir)
                    (map (comp slurp io/file))
                    (mapcat split-statements)
                    (keep parse-create-table))]
    {:tables (into {} (map (fn [t] [(:table t) t])) tables)}))

(defn all-table-names
  "Keyword table names (excluding framework migration-tracking tables)."
  [{:keys [tables]}]
  (->> (keys tables)
       (remove #(contains? #{"schema_migrations" "ragtime_migrations"} %))
       (map keyword)
       vec))

(defn table-info
  "The parse-create-table map for a table name (accepts keyword or string)."
  [ctx table-name]
  (get-in ctx [:tables (name table-name)]))

(defn columns-of
  "Column maps for a table."
  [ctx table-name]
  (seq (or (:columns (table-info ctx table-name)) [])))

(defn foreign-keys-of
  "FK metadata [{:column :references-table :references-column} ...] (keywords,
   matching the live-DB path used by engine/scaffold.clj), plus
   :on-delete/:on-update action keywords when the DDL declares them."
  [ctx table-name]
  (mapv (fn [fk]
          (cond-> (-> (select-keys fk [:column :references-table :references-column])
                      (update :column keyword)
                      (update :references-table keyword)
                      (update :references-column keyword))
            (:on-delete fk) (assoc :on-delete (:on-delete fk))
            (:on-update fk) (assoc :on-update (:on-update fk))))
        (or (:foreign-keys (table-info ctx table-name)) [])))

(defn primary-key-of
  "The primary key column name (first single-column PK, else \"id\")."
  [ctx table-name]
  (let [pks (or (:primary-keys (table-info ctx table-name)) [])
        single (first (filter #(= 1 (count %)) pks))]
    (or (some-> single first str/lower-case) "id")))

(defn unique-on-columns?
  "True when the given columns form a unique constraint (composite allowed)."
  [ctx table-name columns]
  (let [target (set (map str columns))
        uniques (map set (or (:unique-keys (table-info ctx table-name)) []))]
    (boolean (some #(= target %) uniques))))

(defn column-unique?
  "True when a single column carries a unique constraint."
  [ctx table-name column]
  (unique-on-columns? ctx table-name [column]))

(defn referencing-tables
  "Tables that reference the given table (reverse FK lookup) as
   [{:table keyword :foreign-key keyword :column keyword} ...]."
  [ctx table-name]
  (let [target (name table-name)]
    (into []
          (mapcat (fn [[tname info]]
                    (let [fks (for [fk (:foreign-keys info)
                                    :when (= target (:references-table fk))]
                                {:table (keyword tname)
                                 :foreign-key (keyword (:column fk))
                                 :column :id})]
                      fks)))
          (:tables ctx))))