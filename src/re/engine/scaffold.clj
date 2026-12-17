(ns re.engine.scaffold
  "Scaffolding engine - generates entity configurations from database tables.
   
   Usage:
     lein scaffold products
     lein scaffold products --rights [A S]
     lein scaffold products categories orders
     lein scaffold --all
     lein scaffold products --interactive
     lein scaffold libros --offline   (from migration DDL, no DB needed)
     lein scaffold libros --ai        (AI-assisted hooks with a local Ollama)
     lein scaffold --stats            (show recorded AI scaffold learning metrics)"
  (:require
   [clojure.edn :as edn]
   [clojure.string :as str]
   [clojure.java.io :as io]
   [clojure.java.jdbc :as jdbc]
   [re.engine.scaffold-ai :as ai]
   [re.engine.schema :as schema]
   [re.models.crud :as crud]))

(def ^:dynamic *schema-ctx*
  "When bound to a re.engine.schema map, table/column/FK metadata is read from
   the project's migration DDL instead of a live JDBC connection. Used by the
   offline path: `lein scaffold --offline ...` (or automatic fallback when no
   reachable database). Each scaffold call binds this var so the shared provider
   functions below transparently serve either source."
  nil)

(defn get-base-ns
  "Gets the base namespace (project name) from the current namespace"
  []
  (-> (namespace ::_)
      (str/split #"\.")
      first))

(defn hooks-path
  "Returns the path to hooks directory for this project"
  []
  (str "src/" (get-base-ns) "/hooks/"))

(defn hook-namespace-segment
  "Converts entity/table names to valid Clojure namespace segments.
   Example: employee_profiles -> employee-profiles"
  [entity-name]
  (-> (name entity-name)
      (str/replace #"_" "-")))

(def sql-type-map
  "Maps SQL types to entity field types"
  {;; Text types
   "VARCHAR" :text
   "CHAR" :text
   "TEXT" :textarea
   "LONGTEXT" :textarea
   "MEDIUMTEXT" :textarea
   "TINYTEXT" :text

   ;; Numeric types
   "INT" :number
   "INTEGER" :number
   "BIGINT" :number
   "SMALLINT" :number
   "TINYINT" :number
   "DECIMAL" :decimal
   "NUMERIC" :decimal
   "FLOAT" :decimal
   "DOUBLE" :decimal
   "REAL" :decimal

   ;; Date/Time types
   "DATE" :date
   "DATETIME" :datetime
   "TIMESTAMP" :datetime
   "TIME" :text

   ;; Boolean types
   "BOOLEAN" :checkbox
   "BOOL" :checkbox
   "BIT" :checkbox

   ;; Binary types
   "BLOB" :file
   "BYTEA" :file
   "BINARY" :file})

(defn detect-field-type
  "Detects field type from SQL column info"
  [column-info]
  (let [sql-type (str/upper-case (or (:type_name column-info)
                                     (:column_type column-info)
                                     "TEXT"))
        column-name (str/lower-case (:column_name column-info))
        size (:column_size column-info 0)]

    (cond
      ;; Convention-based detection
      (re-find #"email|mail|e_mail" column-name) :email
      (re-find #"password|passwd|pwd" column-name) :password
      (re-find #"phone|tel|mobile|cell" column-name) :text
      (re-find #"url|website|link|uri" column-name) :text
      (re-find #"description|comment|note|memo|text" column-name) :textarea
      (and (re-find #"VARCHAR|CHAR" sql-type) (> size 255)) :textarea

      ;; Type-based detection
      :else (or (get sql-type-map (first (str/split sql-type #"[(]")))
                :text))))

(defn humanize-label
  "Converts field name to human-readable label"
  [field-name]
  (->> (str/split (name field-name) #"[_-]")
       (map str/capitalize)
       (str/join " ")))

(defn get-catalog-from-connection
  "Extracts the database/catalog name from a JDBC connection.
   For MySQL, this is critical for metadata queries."
  [connection]
  (try
    (.getCatalog ^java.sql.Connection connection)
    (catch Exception e
      (println "[WARN] Could not get catalog from connection:" (.getMessage e))
      nil)))

(defn normalize-table-name
  "Normalizes table name for metadata queries.
   MySQL is case-sensitive depending on OS, so we try the original name first."
  [table-name]
  (name table-name))

(defn get-table-columns
  "Gets column information for a table. Serves migration DDL when *schema-ctx*
   is bound, otherwise introspects the live JDBC connection."
  [table-name conn-key]
  (if-let [ctx *schema-ctx*]
    (vec (schema/columns-of ctx table-name))
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                table (normalize-table-name table-name)
                ;; Try with catalog first (important for MySQL)
                rs (.getColumns metadata catalog nil table nil)
                columns (jdbc/metadata-result rs)]
            (if (seq columns)
              (vec columns)
              ;; Fallback: try uppercase table name
              (let [table-upper (str/upper-case table)
                    rs-upper (.getColumns metadata catalog nil table-upper nil)
                    columns-upper (jdbc/metadata-result rs-upper)]
                (vec columns-upper)))))
        (catch Exception e
          (println "[ERROR] Failed to introspect table:" table-name)
          (.printStackTrace e)
          [])))))

(defn get-primary-key
  "Gets primary key column for a table. Serves migration DDL when *schema-ctx*
   is bound, otherwise introspects the live JDBC connection."
  [table-name conn-key]
  (if-let [ctx *schema-ctx*]
    (schema/primary-key-of ctx table-name)
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                table (normalize-table-name table-name)
                rs (.getPrimaryKeys metadata catalog nil table)
                pks (jdbc/metadata-result rs)]
            (if (seq pks)
              (:column_name (first pks))
              ;; Fallback: try uppercase
              (let [table-upper (str/upper-case table)
                    rs-upper (.getPrimaryKeys metadata catalog nil table-upper)
                    pks-upper (jdbc/metadata-result rs-upper)]
                (or (:column_name (first pks-upper)) "id")))))
        (catch Exception _
          (println "[WARN] Failed to get primary key for" table-name "- using 'id'")
          "id")))))

(def ^:private jdbc-rule->fk-action
  "java.sql.DatabaseMetaData FK delete/update rule codes -> :on-delete/:on-update
   keywords (importedKeyCascade=0 .. importedKeySetDefault=4)."
  {0 :cascade 1 :restrict 2 :set_null 3 :no_action 4 :set_default})

(defn- fk-with-actions
  "Add :on-delete/:on-update keywords to a JDBC-derived FK map when the driver
   reports the rules (getImportedKeys results carry :delete_rule/:update_rule)."
  [fk]
  (cond-> (select-keys fk [:column :references-table :references-column])
    (contains? fk :delete_rule)
    (assoc :on-delete (get jdbc-rule->fk-action (:delete_rule fk) :no_action))
    (contains? fk :update_rule)
    (assoc :on-update (get jdbc-rule->fk-action (:update_rule fk) :no_action))))

(defn get-foreign-keys
  "Gets foreign key relationships for a table. Serves migration DDL when
   *schema-ctx* is bound, otherwise introspects the live JDBC connection."
  [table-name conn-key]
  (if-let [ctx *schema-ctx*]
    (vec (schema/foreign-keys-of ctx table-name))
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                table (normalize-table-name table-name)
                rs (.getImportedKeys metadata catalog nil table)
                fks (jdbc/metadata-result rs)]
            (if (seq fks)
              (mapv (fn [fk]
                      (fk-with-actions
                       {:column (keyword (str/lower-case (:fkcolumn_name fk)))
                        :references-table (keyword (str/lower-case (:pktable_name fk)))
                        :references-column (keyword (str/lower-case (:pkcolumn_name fk)))
                        :delete_rule (:delete_rule fk)
                        :update_rule (:update_rule fk)}))
                    fks)
              ;; Fallback: try uppercase
              (let [table-upper (str/upper-case table)
                    rs-upper (.getImportedKeys metadata catalog nil table-upper)
                    fks-upper (jdbc/metadata-result rs-upper)]
                (mapv (fn [fk]
                        (fk-with-actions
                         {:column (keyword (str/lower-case (:fkcolumn_name fk)))
                          :references-table (keyword (str/lower-case (:pktable_name fk)))
                          :references-column (keyword (str/lower-case (:pkcolumn_name fk)))
                          :delete_rule (:delete_rule fk)
                          :update_rule (:update_rule fk)}))
                      fks-upper)))))
        (catch Exception _
          (println "[WARN] Failed to get foreign keys for" table-name)
          [])))))

(defn get-all-tables
  "Gets list of all tables in database (excluding system tables). Serves the
   migration-DDL table list when *schema-ctx* is bound."
  [conn-key]
  (if-let [ctx *schema-ctx*]
    (schema/all-table-names ctx)
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                rs (.getTables metadata catalog nil "%" (into-array String ["TABLE"]))
                tables (jdbc/metadata-result rs)
                ;; Filter out system tables (including MySQL system tables)
                filtered (remove #(let [name (str/lower-case (:table_name %))]
                                    (or (str/starts-with? name "sqlite_")
                                        (str/starts-with? name "pg_")
                                        (str/starts-with? name "mysql_")
                                        (str/starts-with? name "sys_")
                                        (str/starts-with? name "information_schema")
                                        (str/starts-with? name "performance_schema")
                                        (= name "schema_migrations")
                                        (= name "ragtime_migrations")))
                                 tables)]
            (mapv #(keyword (str/lower-case (:table_name %))) filtered)))
        (catch Exception e
          (println "[ERROR] Failed to get table list")
          (.printStackTrace e)
          [])))))

(defn get-referencing-tables
  "Gets tables that reference the given table (reverse foreign keys for subgrids).
   Returns [{:table :child_table :foreign-key :parent_id} ...]. Serves migration
   DDL when *schema-ctx* is bound, otherwise introspects the live connection."
  [table-name conn-key]
  (if-let [ctx *schema-ctx*]
    (vec (schema/referencing-tables ctx table-name))
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                table (normalize-table-name table-name)
                ;; Get exported keys = tables that reference this table
                rs (.getExportedKeys metadata catalog nil table)
                refs (jdbc/metadata-result rs)]
            (if (seq refs)
              (mapv (fn [ref]
                      {:table (keyword (str/lower-case (:fktable_name ref)))
                       :foreign-key (keyword (str/lower-case (:fkcolumn_name ref)))
                       :column (keyword (str/lower-case (:pkcolumn_name ref)))})
                    refs)
              ;; Fallback: try uppercase
              (let [table-upper (str/upper-case table)
                    rs-upper (.getExportedKeys metadata catalog nil table-upper)
                    refs-upper (jdbc/metadata-result rs-upper)]
                (mapv (fn [ref]
                        {:table (keyword (str/lower-case (:fktable_name ref)))
                         :foreign-key (keyword (str/lower-case (:fkcolumn_name ref)))
                         :column (keyword (str/lower-case (:pkcolumn_name ref)))})
                      refs-upper)))))
        (catch Exception _
          (println "[WARN] Failed to get referencing tables for" table-name)
          [])))))

(defn get-parent-tables
  "Gets tables that this table is a subgrid of (tables that reference back to us).
   Returns set of parent table keywords that have this table as a subgrid."
  [table-name conn-key]
  (let [all-tables (get-all-tables conn-key)]
    (into #{}
          (for [parent-table all-tables
                :let [refs (get-referencing-tables parent-table conn-key)
                      has-this-as-subgrid? (some #(= (:table %) (keyword table-name)) refs)]
                :when has-this-as-subgrid?]
            parent-table))))

(def ^:private audit-column-names
  "Column names that trigger the automatic audit trail. Generated as hidden fields."
  #{:created_by :created_at :modified_by :modified_at})

(defn- audit-column? [column-name]
  (contains? audit-column-names column-name))

(declare get-display-field-name needs-name-concatenation?)

(defn- fk-column-label
  "Human label for an FK column: 'estado_id' -> 'Estado'."
  [column-name]
  (-> (name column-name)
      (str/replace #"_id$" "")
      humanize-label))

(defn generate-field
  "Generates field configuration from column info"
  [column-info foreign-keys parent-tables conn-key]
  (let [column-name (keyword (str/lower-case (:column_name column-info)))
        field-type (detect-field-type column-info)
        is-nullable (not= 0 (:nullable column-info))
        is-pk (= "YES" (:is_autoincrement column-info))
        fk (first (filter #(= (:column %) column-name) foreign-keys))]

    (cond
      ;; Primary key
      is-pk
      {:id column-name
       :label "ID"
       :type :hidden}

      ;; Foreign key
      fk
      (if (= :cascade (:on-delete fk))
        ;; Owned child link (ON DELETE CASCADE): rendered as a hidden subgrid
        ;; link on the parent, never a standalone dropdown.
        {:id column-name
         :label (fk-column-label column-name)
         :type :hidden}
        ;; Lookup FK: a selectable dropdown carrying the full accurate contract.
        (let [display-field (get-display-field-name (:references-table fk) conn-key)
              composite? (needs-name-concatenation? (:references-table fk) conn-key)
              fk-field (cond
                         composite? [:nombre :apellido_paterno]
                         display-field [display-field]
                         :else [:id])
              base {:id column-name
                    :label (fk-column-label column-name)
                    :type :fk
                    :fk (:references-table fk)
                    :fk-field fk-field
                    :fk-can-create? true
                    :required? (not is-nullable)
                    :hidden-in-grid? true}]
          (cond-> base
            composite? (assoc :fk-separator " — "))))

      ;; Audit metadata columns - auto-managed, hidden from forms and grids
      (audit-column? column-name)
      {:id column-name
       :label (humanize-label column-name)
       :type :hidden
       :hidden-in-form? true}

      ;; Regular field
      :else
      (let [base {:id column-name
                  :label (humanize-label column-name)
                  :type field-type}]
        (cond-> base
          (not is-nullable) (assoc :required? true)
          (= field-type :text) (assoc :placeholder (str (humanize-label column-name) "..."))
          (= field-type :textarea) (assoc :placeholder (str (humanize-label column-name) "..."))
          (= field-type :email) (assoc :placeholder "user@example.com")
          (= field-type :checkbox) (assoc :options [{:value "T"} {:value "F"}]))))))

(defn get-display-field-name
  "Gets the display field name for a foreign key reference.
  Prefers common human-readable fields (title/name/description)."
  [fk-table conn-key]
  (let [columns (get-table-columns fk-table conn-key)
        column-names (map #(keyword (str/lower-case (:column_name %))) columns)]
    (cond
      ;; Check for title-like field
      (some #{:titulo :title} column-names)
      (if (some #{:titulo} column-names) :titulo :title)

      ;; Check for name-like field
      (some #{:nombre :name} column-names)
      (if (some #{:nombre} column-names) :nombre :name)

      ;; Check for descripcion
      (some #{:descripcion :description} column-names)
      (if (some #{:descripcion} column-names) :descripcion :description)

      ;; Fallback to second column (skip id)
      :else (second column-names))))

(defn needs-name-concatenation?
  "Checks if a table needs CONCAT for full names (has nombre + apellido_paterno)"
  [fk-table conn-key]
  (let [columns (get-table-columns fk-table conn-key)
        column-names (map #(keyword (str/lower-case (:column_name %))) columns)]
    (and (some #{:nombre} column-names)
         (some #{:apellido_paterno} column-names))))

(defn generate-display-field
  "Companion :grid-only? display field for a lookup FK, named
   <fk-minus-_id>_<first-fk-field> so it matches the JOIN alias generated by
   generate-queries (estado_id + [:nombre] -> :estado_nombre). Skipped when the
   display column falls back to :id."
  [field _conn-key]
  (let [col (name (:id field))
        disp (first (:fk-field field))]
    (when (and disp (not= "id" (name disp)))
      {:id (keyword (str (str/replace col #"_id$" "") "_" (name disp)))
       :label (:label field)
       :type :text
       :grid-only? true})))

(defn generate-queries
  "Generates queries with JOINs that bring the parent's display value for lookup
   FKs. Built alias names match the companion :grid-only? fields so the grid
   renders them. Owned child links (ON DELETE CASCADE) get no JOIN: their value
   is fixed by the parent context."
  [table-name foreign-keys conn-key]
  (let [pk-col (or (some-> (get-primary-key table-name conn-key)
                           str/lower-case)
                   "id")
        joins-wanted (remove #(= :cascade (:on-delete %)) foreign-keys)]
    (if (empty? joins-wanted)
      ;; No lookup FKs - simple query
      {:list (str "SELECT * FROM " (name table-name) " ORDER BY " pk-col " DESC")
       :get (str "SELECT * FROM " (name table-name) " WHERE " pk-col " = ?")}

      ;; Has lookup FKs - build JOIN query
      (let [;; Use first 3 letters for main table to reduce conflicts
            table-alias (let [n (name table-name)]
                          (if (> (count n) 2)
                            (subs n 0 3)
                            n))
            ;; Track used aliases to avoid duplicates
            used-aliases (atom #{table-alias})
            joins (for [fk joins-wanted
                        :let [fk-table (:references-table fk)
                              fk-col (:column fk)
                              ;; Generate unique alias (3 letters)
                              base-alias (let [n (name fk-table)]
                                           (if (> (count n) 2)
                                             (subs n 0 3)
                                             n))
                              fk-alias (loop [alias base-alias
                                              suffix 1]
                                         (if (contains? @used-aliases alias)
                                           (recur (str base-alias suffix) (inc suffix))
                                           (do
                                             (swap! used-aliases conj alias)
                                             alias)))
                              display-field (get-display-field-name fk-table conn-key)
                              composite? (needs-name-concatenation? fk-table conn-key)
                              disp (cond
                                     composite? :nombre
                                     display-field display-field
                                     :else nil)
                              display-col (when (and disp (not= "id" (name disp)))
                                            (str (str/replace (name fk-col) #"_id$" "")
                                                 "_" (name disp)))]
                        :when display-col]
                       {:join (str " LEFT JOIN " (name fk-table) " " fk-alias
                                    " ON " table-alias "." (name fk-col) " = " fk-alias ".id")
                         :select (str (if composite?
                                        (str "CONCAT(" fk-alias ".nombre, ' ', "
                                             fk-alias ".apellido_paterno)")
                                        (str fk-alias "." (name disp)))
                                     " as " display-col)})
            select-clause (str "SELECT " table-alias ".*"
                               (when (seq joins)
                                 (str ", " (str/join ", " (map :select joins)))))
            from-clause (str " FROM " (name table-name) " " table-alias)
            join-clause (str/join "" (map :join joins))
            order-clause (str " ORDER BY " table-alias "." pk-col " DESC")]

        {:list (str select-clause from-clause join-clause order-clause)
         :get (str "SELECT * FROM " (name table-name) " WHERE " pk-col " = ?")}))))

(defn get-subgrid-icon
  "Returns a generic Bootstrap icon for a table based on broad name patterns."
  [table-name]
  (let [name-str (str/lower-case (name table-name))]
    (cond
      (re-find #"log|audit|history" name-str) "bi bi-journal-text"
      (re-find #"doc|file|attachment" name-str) "bi bi-file-earmark-text"
      (re-find #"user|person|employee|profile" name-str) "bi bi-person"
      (re-find #"project|task|work" name-str) "bi bi-kanban"
      :else "bi bi-list-ul")))

(defn get-menu-icon
  "Returns a smart generic Bootstrap icon for an entity/table."
  [table-name]
  (let [name-str (str/lower-case (name table-name))]
    (cond
      (re-find #"report|print|export" name-str) "bi bi-print"
      (re-find #"invoice|payment|billing|price|cost|finance|money" name-str) "bi bi-cash-stack"
      (re-find #"doc|file|attachment" name-str) "bi bi-file-earmark-text"
      (re-find #"image|photo|media|gallery" name-str) "bi bi-image"
      (re-find #"user|person|employee|profile|contact|customer|client" name-str) "bi bi-person"
      (re-find #"team|group|department|organization|company" name-str) "bi bi-people"
      (re-find #"project|task|ticket|board|sprint" name-str) "bi bi-kanban"
      (re-find #"product|item|catalog|inventory|stock" name-str) "bi bi-box-seam"
      (re-find #"order|purchase|sale|checkout" name-str) "bi bi-cart"
      (re-find #"log|audit|history|event" name-str) "bi bi-journal-text"
      (re-find #"setting|config|preference|option" name-str) "bi bi-gear"
      :else "bi bi-table")))

(defn- unique-index-on-columns?
  "Returns true if the given columns are covered by a unique index on the table.
   Useful for identifying composite unique FK constraints on junction tables.
   Serves migration DDL (UNIQUE constraints) when *schema-ctx* is bound."
  [table-name columns conn-key]
  (if-let [ctx *schema-ctx*]
    (schema/unique-on-columns? ctx table-name columns)
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                table (normalize-table-name table-name)
                rs (.getIndexInfo metadata catalog nil table false true)
                indexes (jdbc/metadata-result rs)
                indexes-by-name (group-by :index_name indexes)
                target-set (set columns)]
            (boolean
             (some (fn [[index-name rows]]
                     (let [non-unique (:non_unique (first rows))
                           unique? (or (false? non-unique)
                                       (= 0 non-unique))
                           cols (->> rows
                                     (map :column_name)
                                     (remove nil?)
                                     (map #(keyword (str/lower-case %))))]
                       (and index-name
                            unique?
                            (= target-set (set cols))
                            (= (count cols) (count target-set)))))
                   indexes-by-name))))
        (catch Exception _ false)))))

(defn- junction-table?
  "Best-effort detection for many-to-many junction tables.
   A table is considered a junction when it has at least 2 FKs and either few
   non-FK business columns or a composite unique FK constraint."
  [table-name conn-key]
  (let [fks (get-foreign-keys table-name conn-key)
        fk-cols (set (map :column fks))
        columns (->> (get-table-columns table-name conn-key)
                     (map (comp keyword str/lower-case :column_name))
                     (remove nil?))
        non-meta-cols (remove #{:id :created_at :updated_at :deleted_at
                                :created_by :modified_by :modified_at} columns)
        business-cols (remove fk-cols non-meta-cols)]
    (and (>= (count fks) 2)
         (or (<= (count business-cols) 2)
             (unique-index-on-columns? table-name fk-cols conn-key)))))

(defn- fk-column-unique?
  "Returns true if the given foreign key column has a unique index on the
   child table, which implies a 1:1 relationship rather than 1:N.
   Serves migration DDL (UNIQUE constraints) when *schema-ctx* is bound."
  [table-name fk-column conn-key]
  (if-let [ctx *schema-ctx*]
    (schema/column-unique? ctx table-name fk-column)
    (let [conn (get crud/dbs conn-key :default)
          db-spec (if (map? conn) conn (crud/build-db-spec conn))]
      (try
        (with-open [connection (jdbc/get-connection db-spec)]
          (let [metadata (.getMetaData connection)
                catalog (get-catalog-from-connection connection)
                table (normalize-table-name table-name)
                rs (.getIndexInfo metadata catalog nil table false true)
                indexes (jdbc/metadata-result rs)
                indexes-by-name (group-by :index_name indexes)]
            (boolean
             (some (fn [[index-name rows]]
                     (let [non-unique (:non_unique (first rows))
                           unique? (or (false? non-unique)
                                       (= 0 non-unique))
                           cols (->> rows
                                     (map :column_name)
                                     (remove nil?)
                                     (map #(keyword (str/lower-case %))))]
                       (and index-name
                            unique?
                            (= [fk-column] cols))))
                   indexes-by-name))))
        (catch Exception _ false)))))

(defn- classify-subgrid-relationship
  "Classifies child relationship type for parent -> child subgrid.
   Returns one of :one-to-one, :one-to-many, :many-to-many."
  [_parent-table child-table fk-column conn-key]
  (let [child-pk (-> (get-primary-key child-table conn-key)
                     str/lower-case
                     keyword)]
    (cond
      (junction-table? child-table conn-key) :many-to-many
      (= child-pk fk-column) :one-to-one
      (fk-column-unique? child-table fk-column conn-key) :one-to-one
      :else :one-to-many)))

(defn- get-many-to-many-side
  "When child-table is a junction table, returns {:related-entity :skills :related-fk :skill_id}"
  [_parent-table child-table fk-column conn-key]
  (let [child-fks (get-foreign-keys child-table conn-key)
        other-fk  (first (remove #(= (:column %) fk-column) child-fks))]
    {:related-entity (:references-table other-fk)
     :related-fk     (:column other-fk)}))

(defn generate-subgrids
  "Generates relationship-aware subgrid configurations for tables that reference this table.
   Includes :relationship-type, :related-fk etc. for the rendering layer."
  [table-name conn-key]
  (let [refs (->> (get-referencing-tables table-name conn-key)
                  (remove #(= (:table %) table-name)))]
    (when (seq refs)
      (mapv (fn [ref]
              (let [child-table (:table ref)
                    fk-column   (:foreign-key ref)
                    rel-type    (classify-subgrid-relationship table-name child-table fk-column conn-key)
                    m2m-side    (when (= rel-type :many-to-many)
                                  (get-many-to-many-side table-name child-table fk-column conn-key))
                    related-entity (:related-entity m2m-side)
                    related-fk     (:related-fk m2m-side)
                    title (if (and (= rel-type :many-to-many) related-entity)
                            (str (humanize-label related-entity) " (via " (humanize-label child-table) ")")
                            (humanize-label child-table))]
                (cond-> {:entity            child-table
                         :title             title
                         :foreign-key       fk-column
                         :icon              (get-subgrid-icon child-table)
                         :label             title
                         :relationship-type rel-type}
                  (= rel-type :many-to-many)
                  (assoc :through-table  child-table
                         :related-entity related-entity
                         :related-fk     related-fk))))
            refs))))

(defn generate-entity-config
  "Generates complete entity configuration from table schema"
  [table-name & {:keys [conn rights title]
                 :or {conn :default
                      rights ["U" "A" "S"]
                      title nil}}]
  (let [columns (get-table-columns table-name conn)
        fks (get-foreign-keys table-name conn)
        parent-tables (get-parent-tables table-name conn)
        base-fields (mapv #(generate-field % fks parent-tables conn) columns)

        ;; Generate companion display fields for each lookup FK (insert after the FK field)
        fields-with-display (reduce
                             (fn [acc field]
                               (if (= :fk (:type field))
                                 ;; FK field - add it and its companion display field
                                 (if-let [df (generate-display-field field conn)]
                                   (conj acc field df)
                                   (conj acc field))
                                 ;; Regular/hidden field - just add it
                                 (conj acc field)))
                             []
                             base-fields)

        table-title (or title (humanize-label table-name))
        subgrids (generate-subgrids table-name conn)
        has-parent? (seq fks)
        has-children? (seq subgrids)
        menu-hidden? (and has-parent? (not has-children?))
        queries (generate-queries table-name fks conn)]

    (cond-> {:entity (keyword table-name)
             :title table-title
             :table (name table-name)
             :connection conn
             :rights rights
             :mode :parameter-driven
             :menu-order 999
             :menu-icon (get-menu-icon table-name)

             :fields fields-with-display

             :queries queries

             :actions {:new true :edit true :delete true}}

      ;; Hide leaf child entities from top-level menu.
      menu-hidden? (assoc :menu-hidden true)

      ;; Add subgrids if any tables reference this one
      (seq subgrids) (assoc :subgrids subgrids))))

;; ---------------------------------------------------------------------------
;; Smart hook generation - generic behavior implied by the table's columns
;; ---------------------------------------------------------------------------
;;
;; A handful of hook behaviors follow directly from column names and need no
;; business knowledge. Each is triggered by a DDL-detectable pattern, uses only
;; the framework's own utilities, and stays defensive: it fills a column only
;; when it is blank and never clobbers user input.
;;
;;   password/passwd column  -> before-save hashes the value (idempotent)
;;   slug + name-ish column  -> before-save slugifies from the name column
;;   token/api_key/uuid col  -> before-save fills a random UUID when blank

(def ^:private password-column-names
  #{"password" "passwd"})
(def ^:private slug-column-names
  #{"slug" "slug_url" "slug-url"})
(def ^:private slug-source-column-names
  #{"nombre" "titulo" "name" "title" "descripcion" "description"})
(def ^:private token-column-names
  #{"token" "api_key" "apikey" "uuid" "guid" "reset_token"
    "confirmation_token" "activation_token" "verification_token"
    "share_token" "otp"})

(defn smart-hook-patterns
  "Which generic before-save behaviors are implied by a table's column names
   (strings, as reported by get-table-columns). Returns a map with nil values
   for patterns that do not apply:
   {:password-col <col> :slug-col <col> :slug-source <col> :token-col <col>}."
  [column-names]
  (let [names (set (map str/lower-case (remove nil? column-names)))
        first-of (fn [candidates]
                   (first (filter #(contains? names %) candidates)))
        slug-col (first-of ["slug" "slug_url" "slug-url"])]
    {:password-col (first-of ["password" "passwd"])
     :slug-col     slug-col
     :slug-source  (when slug-col
                     (first-of ["nombre" "titulo" "name" "title"
                                "descripcion" "description"]))
     :token-col    (first-of ["token" "api_key" "apikey" "uuid" "guid"
                              "reset_token" "confirmation_token"
                              "activation_token" "verification_token"
                              "share_token" "otp"])}))

(defn- password-save-clause
  "cond-> clause hashing :password-col when it holds an unhashed value."
  [col]
  (str "(and (seq (:" col " params))\n"
       "     (not (re-find #\"^[a-z0-9-]+\\+[a-z0-9-]+\\$\" (:" col " params))))\n"
       "(assoc :" col " (hashers/derive (:" col " params)))"))

(defn- slug-save-clause
  "cond-> clause filling :slug-col from :source-col when the slug is blank."
  [slug-col source-col]
  (str "(and (str/blank? (:" slug-col " params))\n"
       "     (seq (:" source-col " params)))\n"
       "(assoc :" slug-col " (util/slugify (:" source-col " params)))"))

(defn- token-save-clause
  "cond-> clause filling :token-col with a fresh UUID when blank."
  [col]
  (str "(str/blank? (:" col " params))\n"
       "(assoc :" col " (util/uuid))"))

(defn- re-indent-clause
  "Indents the tail lines of a two-line cond-> clause so the body lines up
   beneath its test."
  [clause n]
  (let [padding (apply str (repeat n " "))]
    (str/join "\n"
              (map-indexed (fn [i line] (if (zero? i) line (str padding line)))
                           (str/split-lines clause)))))

(defn- smart-before-save-body
  "The before-save fn body: a cond-> filling detected columns defensively, or a
   plain pass-through when no pattern applies."
  [patterns]
  (let [clauses (keep identity
                      [(when (:password-col patterns)
                         (password-save-clause (:password-col patterns)))
                       (when (and (:slug-col patterns) (:slug-source patterns))
                         (slug-save-clause (:slug-col patterns) (:slug-source patterns)))
                       (when (:token-col patterns)
                         (token-save-clause (:token-col patterns)))])]
    (if (seq clauses)
      (str "(if (map? params)\n"
           "  (cond-> params\n"
           "    " (str/join "\n\n    " (map #(re-indent-clause % 4) clauses)) ")\n"
           "  params)")
      "params")))
 
(defn- hook-requires
  "The (:require ...) clause needed by the generated body for `patterns`."
  [patterns]
  (let [lines (cond-> []
                (or (:slug-col patterns) (:token-col patterns))
                (conj "[clojure.string :as str]" "[re.models.util :as util]")
                (:password-col patterns)
                (conj "[buddy.hashers :as hashers]"))]
    (when (seq lines)
      (str "  (:require\n   " (str/join "\n   " lines) ")"))))

(defn- fk-guidance-doc
  "Commented FK-aware guidance for heuristic stubs: lists the links detected on
   this table and shows (as comments only) how a cross-table effect would touch a
   parent row. The scaffolder never writes unconfirmed cross-table code; this
   raises the ceiling of the plain stub without any runtime risk."
  [fks]
  (when (seq fks)
    (str "\n;; Enlaces FK detectados en esta tabla (para efectos cruzados, p. ej.\n"
         ";; actualizar el registro padre al guardar o borrar un hijo):\n"
         (str/join "\n" (map (fn [{:keys [column references-table references-column]}]
                               (str ";;   " (name column) " -> " (name references-table)
                                    "(" (name references-column) ")"))
                             fks))
         "\n;;\n"
         ";; Para aplicarlos, descomenta y adapta dentro de after-save / before-delete\n"
         ";; (agrega [re.models.crud :as crud] a los requires):\n"
         ";;   (crud/Update \"<tabla-padre>\" {:<campo-padre> <valor>} [\"id = ?\" (:<columna-fk> row)])\n"
         "\n")))

(defn generate-hook-stub
  "Generates a hook namespace for an entity: defensive identity functions,
   enriched with generic before-save behavior derived from the table's column
   names (password hashing, slug/token filling) when `patterns` (from
   smart-hook-patterns) is provided. `_fields` is kept for call compatibility.
   When `fks` (from get-foreign-keys) is provided, the stub also documents the
   detected cross-table links as commented guidance."
  ([entity-name] (generate-hook-stub entity-name [] nil))
  ([entity-name _fields] (generate-hook-stub entity-name _fields nil))
  ([entity-name _fields patterns] (generate-hook-stub entity-name _fields patterns nil))
  ([entity-name _fields patterns fks]
   (let [base-ns (get-base-ns)
         hook-ns-segment (hook-namespace-segment entity-name)]
     (str "(ns " base-ns ".hooks." hook-ns-segment
          (when (seq (filter some? (vals patterns)))
            (str "\n" (hook-requires patterns)))
          ")\n\n"
          ";; Convención de argumentos de los hooks (lo que recibe cada uno):\n"
          ";;   params  - query params (before-load y after-load) o el registro del\n"
          ";;             formulario a guardar (before-save)\n"
          ";;   rows    - los registros devueltos por la consulta (after-load)\n"
          ";;   row     - el registro recién guardado (after-save) o el registro que\n"
          ";;             existía en la BD antes del borrado (before/after-delete)\n"
          ";;   id      - el id del registro que se está borrando (before/after-delete)\n"
          ";;   result  - resultado de la operación en la BD (after-save / after-delete)\n"
          ";;\n"
          ";; Ejemplo breve:\n"
          ";;   (before-save {:nombre \"Ana\" :password \"clave\"})\n"
          ";;     -> el mismo mapa, con :password ya encriptada (o igual si no hay cambios)\n"
          ";;   (after-load rows params)\n"
          ";;     -> las filas tal cual\n"
          ";;   (after-save row result)\n"
          ";;     -> el retorno se ignora: solo lógica extra (log, avisos, etc.),\n"
          ";;        no para cambiar el resultado del guardado\n"
          ";;   (before-delete id row)\n"
          ";;     -> el retorno se ignora: revisión previa (avisa, chequea permisos);\n"
          ";;        si necesitas impedir el borrado, lanza una excepción\n"
          ";;   (after-delete id row result)\n"
          ";;     -> el retorno se ignora: solo lógica extra (log, avisos, etc.)\n\n"
          (fk-guidance-doc fks)
          "(defn before-save\n"
           "  \"Hook previo al guardado. Comportamiento derivado de las columnas\n"
           "   de la tabla (llena solo valores vacios, nunca pisa datos del usuario).\"\n"
           "  [params]\n"
           "  " (smart-before-save-body patterns) ")\n\n"
          "(defn before-load [params]\n"
          "  params)\n\n"
          "(defn after-load [rows params]\n"
          "  rows)\n\n"
"(defn after-save [row result])\n\n"
           "(defn before-delete [id row])\n\n"
           "(defn after-delete [id row result])\n"))))

(defn- hook-refs
  "The :hooks map pointing an entity config at its generated hook namespace, so
   the stubs actually run (previously hook files were written but never wired
   into the entity config)."
  [table-name]
  (let [pfx (str (get-base-ns) ".hooks." (hook-namespace-segment table-name) "/")]
    (into {}
          (map (fn [fn-name] [(keyword fn-name) (keyword (str pfx fn-name))]))
          ["before-load" "after-load" "before-save" "after-save"
           "before-delete" "after-delete"])))

(defn write-hook-stub
  "Writes hook stub file. Overwrites when force? is true. `patterns` enriches
   freshly written files with generic behavior inferred from the schema; `fks`
   (from get-foreign-keys) adds commented cross-table guidance."
  ([entity-name fields patterns]
   (write-hook-stub entity-name fields patterns nil))
  ([entity-name fields patterns fks & {:keys [force?] :or {force? false}}]
   (let [filename (str (hooks-path) entity-name ".clj")
         file (io/file filename)
         existed? (.exists file)]
     (if (and (.exists file) (not force?))
       (println (str "   ⚠️  Hook file already exists: " filename " (use --force to regenerate)"))
       (do
         (io/make-parents file)
         (spit file (generate-hook-stub entity-name fields patterns fks))
         (println (str (if existed? "   Regenerated" "   Generated") " hook stub: " filename)))))))

(defn format-field
  "Formats a field configuration for EDN output as a single line"
  [field]
  (str "\n          {:id " (:id field)
       " :label \"" (:label field) "\""
       " :type " (:type field)
       (when (:fk field) (str " :fk " (:fk field)))
       (when (:fk-field field) (str " :fk-field ["
                                    (str/join " " (map #(str ":" (name %)) (:fk-field field))) "]"))
       (when (:fk-can-create? field) " :fk-can-create? true")
       (when (:required? field) " :required? true")
       (when (:fk-separator field) (str " :fk-separator \"" (:fk-separator field) "\""))
       (when (:fk-header field) (str " :fk-header " (pr-str (:fk-header field))))
       (when (:placeholder field) (str " :placeholder \"" (:placeholder field) "\""))
       (when (:options field) (str " :options " (pr-str (:options field))))
       (when (:hidden-in-form? field) " :hidden-in-form? true")
       (when (:hidden-in-grid? field) " :hidden-in-grid? true")
       (when (:grid-only? field) " :grid-only? true")
       "}"))

(defn format-subgrid
  "Formats a subgrid configuration for EDN output"
  [subgrid]
  (str "\n            {:entity " (:entity subgrid)
       "\n             :title \"" (:title subgrid) "\""
       "\n             :foreign-key " (:foreign-key subgrid)
       "\n             :icon \"" (:icon subgrid) "\""
       "\n             :label \"" (:label subgrid) "\""
       (when-let [rt (:relationship-type subgrid)]
         (str "\n             :relationship-type " rt))
       (when-let [through (:through-table subgrid)]
         (str "\n             :through-table " through))
       (when-let [related (:related-entity subgrid)]
         (str "\n             :related-entity " related))
       (when-let [rfk (:related-fk subgrid)]
         (str "\n             :related-fk " rfk))
       "}"))

(defn generate-edn-content
  "Generates EDN file content."
  [config]
  (let [hooks-map (:hooks config)
        has-subgrids? (seq (:subgrids config))]
    (str "{:entity " (:entity config) "\n"
         " :title \"" (:title config) "\"\n"
         " :table \"" (:table config) "\"\n"
         " :connection " (:connection config) "\n"
         " :rights " (vec (:rights config)) "\n"
         " :mode " (:mode config) "\n"
         " :menu-order " (or (:menu-order config) 999) "\n"
         (when (:menu-hidden config)
           " :menu-hidden true\n")
         (when-let [menu-category (:menu-category config)]
           (str " :menu-category " menu-category "\n"))
         (when-let [menu-category-label (:menu-category-label config)]
           (str " :menu-category-label \"" menu-category-label "\"\n"))
         (when-let [menu-category-order (:menu-category-order config)]
           (str " :menu-category-order " menu-category-order "\n"))
         (when-let [menu-category-icon (:menu-category-icon config)]
           (str " :menu-category-icon \"" menu-category-icon "\"\n"))
         (when-let [menu-icon (:menu-icon config)]
           (str " :menu-icon \"" menu-icon "\"\n"))
         (when-let [dropdown-icon (:dropdown-icon config)]
           (str " :dropdown-icon \"" dropdown-icon "\"\n"))
         " \n"
         " :fields ["
         (str/join "" (map format-field (:fields config)))
         "]\n"
         " \n"
         " :queries {:list \"" (get-in config [:queries :list]) "\"\n"
         "           :get \"" (get-in config [:queries :get]) "\"}\n"
         " \n"
         " :actions {:new " (get-in config [:actions :new])
         " :edit " (get-in config [:actions :edit])
         " :delete " (get-in config [:actions :delete]) "}\n"
(when (seq hooks-map)
            (str " \n"
                 " :hooks {"
                 (str/join "\n         " (map (fn [[k v]]
                                                 (str ":" (name k) " "
                                                      (if (keyword? v) v (str v))))
                                               hooks-map))
                 "}\n"))

         ;; Add subgrids if they exist
         (if has-subgrids?
           (str " \n"
                " :subgrids ["
                (str/join "" (map format-subgrid (:subgrids config)))
                "]}\n")
           "}\n"))))

(defn read-existing-config
  "Reads an existing entity EDN config. Returns nil if file missing or unparseable."
  [entity-name]
  (let [filename (str "resources/entities/" (name entity-name) ".edn")]
    (when (.exists (io/file filename))
      (try
        (edn/read-string (slurp filename))
        (catch Exception e
          (println "[WARN] Could not parse existing config for" entity-name ":" (.getMessage e))
          nil)))))

(defn merge-subgrid-configs
  "Merges newly-scaffolded subgrids into existing ones without losing user changes.
   - New relationships not yet in the file are appended.
   - Existing subgrids gain :relationship-type / :related-fk if they are still missing."
  [existing-subgrids generated-subgrids]
  (let [existing-entities (into #{} (map :entity existing-subgrids))
        new-sgs           (remove #(contains? existing-entities (:entity %)) generated-subgrids)
        ;; Enrich existing entries with freshly detected metadata (only fills nil keys)
        updated-existing  (mapv (fn [sg]
                                  (let [gen (first (filter #(= (:entity %) (:entity sg))
                                                           generated-subgrids))]
                                    (if gen
                                      (merge (select-keys gen [:relationship-type
                                                               :through-table
                                                               :related-entity
                                                               :related-fk])
                                             sg)  ; existing wins for user-set keys
                                      sg)))
                                existing-subgrids)]
    (vec (concat updated-existing new-sgs))))

(defn merge-entity-configs
  "Merges a freshly generated config into an existing one.
   Preserves user customisations (:fields, :title, :queries, :hooks, menu metadata).
   Updates :subgrids by adding new detected relationships."
  [existing generated]
  (let [merged-sgs (merge-subgrid-configs
                    (or (:subgrids existing) [])
                    (or (:subgrids generated) []))
        merged-hooks (or (:hooks existing) (:hooks generated))
        merged-menu (reduce (fn [acc k]
                              (if (contains? acc k)
                                acc
                                (if-let [v (get generated k)]
                                  (assoc acc k v)
                                  acc)))
                            existing
                            [:menu-order
                             :menu-hidden
                             :menu-category
                             :menu-category-label
                             :menu-category-order
                             :menu-category-icon
                             :menu-icon
                             :dropdown-icon])]
    (cond-> merged-menu
      merged-hooks (assoc :hooks merged-hooks)
      (seq merged-sgs) (assoc :subgrids merged-sgs)
      (empty? merged-sgs) (dissoc :subgrids))))

(defn write-entity-config
  "Writes entity configuration to file.
   Default (no --force): merges with existing to preserve customisations.
   --force: overwrites completely.
   Returns [filename op] where op is :created/:merged/:overwritten/:skipped."
  [config & {:keys [force?] :or {force? false}}]
  (let [entity-name (name (:entity config))
        filename    (str "resources/entities/" entity-name ".edn")
        file        (io/file filename)
        exists?     (.exists file)
        existing    (when exists? (read-existing-config (:entity config)))]
    (cond
      (not exists?)
      (do (io/make-parents file)
          (spit file (generate-edn-content config))
          [filename :created])

      force?
      (do (spit file (generate-edn-content config))
          [filename :overwritten])

      (some? existing)
      (let [merged (merge-entity-configs existing config)]
        (spit file (generate-edn-content merged))
        [filename :merged])

      :else
      (do (println "[WARN] Could not read existing config, skipping" filename)
          [filename :skipped]))))

(defn- write-ai-hook!
  "AI-assisted hook path for one table: proposal -> confirmation (unless force?)
   -> apply and learn, or fall back to the heuristic stub when the proposal is
   missing, unverified, or declined. Never writes unconfirmed cross-table code.
   :interactive? adds a confirmation step when an existing hook file would be
   overwritten (even with --force). Returns the hook source written, or nil when
   the existing hook file was kept."
  [table-name columns fks patterns fields & {:keys [force? interactive? model]}]
  (let [hook-file (io/file (hooks-path) (str (name table-name) ".clj"))
        proposal (binding [ai/*ollama-model* (or model ai/default-model)]
                   (ai/propose-hook table-name columns fks (get-base-ns)))]
    (cond
      ;; LLM absent or proposal rejected by verification
      (not (:ok? proposal))
      (do (println (str "  [AI] No se genero hook con IA (" (name (:reason proposal))
                        "); usando stub heuristico."))
          (ai/record-outcome! {:kind :scaffold :table (name table-name)
                               :mode :ai-fallback :ok false :applied false
                               :reason (:reason proposal)
                               :columns (count columns) :fks (count fks)
                               :retrieved (:retrieved proposal 0)})
          (write-hook-stub (name table-name) fields patterns fks :force? force?))

      ;; Verified proposal: confirm unless (--force in non-interactive mode).
      ;; In interactive mode an existing file is always reconfirmed.
      (ai/confirm! (str "  [AI] Aplicar hook generado por IA para " (name table-name)
                        (when (:cross-table? proposal)
                          " (incluye cambios en otras tablas)")
                        (when (and interactive? (.exists hook-file))
                          " (sobrescribe el hook existente)")
                        "? [y/N] ")
                   :force? (and force? (not (and interactive? (.exists hook-file)))))
      (let [src (:source proposal)]
        (io/make-parents hook-file)
        (spit hook-file src)
        (ai/save-learned-example! table-name src)
        (println (str "  [AI] Hook generado con IA aplicado: " hook-file))
        (when (pos? (:retrieved proposal 0))
          (println (str "  [AI] Reutilizo " (:retrieved proposal)
                        " ejemplo(s) aprendido(s) en este proyecto.")))
        (println (str "  [AI] Aprendido para futuros scaffolds en " (ai/examples-dir)))
        (ai/record-outcome! {:kind :scaffold :table (name table-name)
                             :mode :ai :ok true :applied true
                             :cross-table? (:cross-table? proposal)
                             :columns (count columns) :fks (count fks)
                             :retrieved (:retrieved proposal 0)})
        src)

      :else
      (do (println "  [AI] Hook de IA rechazado; usando stub heuristico.")
          (ai/record-outcome! {:kind :scaffold :table (name table-name)
                               :mode :ai :ok false :applied false
                               :reason :declined
                               :columns (count columns) :fks (count fks)
                               :retrieved (:retrieved proposal 0)})
          (write-hook-stub (name table-name) fields patterns fks :force? force?)))))

(defn scaffold-table
  "Scaffolds a single table. Idempotent: merges with existing config by default.

   Schema source resolution:
   - :migrations? true  -> read from resources/migrations/*.sqlite.up.sql only.
   - :migrations? false -> try live DB first; if the table has no columns there
     but exists in the migration DDL, fall back to the migrations silently.
   When a table is not found in either source, nothing is written.

   AI mode (:ai?): hooks are proposed by a local Ollama (see
   re.engine.scaffold-ai), confirmed interactively unless :force?, applied, and
   learned for future runs. Unavailable or rejected proposals degrade to the
   heuristic stub. :interactive? additionally asks before overwriting files."
  [table-name & {:keys [conn rights title force? with-hooks? migrations?
                        ai? interactive? model]
                 :or {conn        :default
                      rights      ["U" "A" "S"]
                      title       nil
                      force?      false
                      with-hooks? true
                      migrations? false
                      ai?         false
                      interactive? false
                      model       nil}}]
  (try
    (println (str "Scaffolding " table-name "..."))

    (let [mctx        (delay (schema/parse-migrations "."))
          db-diverged (empty? (get-table-columns table-name conn))
          use-offline (or migrations?
                          (and db-diverged
                               (some? (schema/table-info @mctx table-name))))
          _ (when (and use-offline (not migrations?))
              (println "  [INFO] Sin columnas en DB; usando DDL de migraciones."))
          schema-ctx (when use-offline @mctx)]
      (binding [*schema-ctx* schema-ctx]
        (let [config (generate-entity-config table-name
                                             :conn   conn
                                             :rights rights
                                             :title  title)]
          (if (and use-offline (nil? (schema/table-info @mctx table-name)))
            (println (str "  [ERROR] Tabla '" table-name "' no existe en migraciones ni base de datos."))
            (let [columns (get-table-columns table-name conn)
                  column-names (map :column_name columns)
                  patterns (when with-hooks? (smart-hook-patterns column-names))
                  config (if with-hooks?
                           (assoc config :hooks (hook-refs table-name))
                           config)
                  fks (when with-hooks? (get-foreign-keys table-name conn))
                  [filename op] (write-entity-config config
                                                     :force? (if (and interactive? force?)
                                                               (ai/confirm! (str "  Sobrescribir config existente de " (name table-name) "? [y/N] "))
                                                               force?))
                  field-count   (count (:fields config))
                  subgrid-count (count (:subgrids config))
                  op-label      (case op
                                  :created     "Created"
                                  :merged      "Updated (merged)"
                                  :overwritten "Overwritten"
                                  :skipped     "Skipped"
                                  "Done")]
              (println (str op-label " " filename))
              (when (= op :merged)
                (println "   ↳ Preserved your customizations, added new relationships only"))
              (when (not= op :skipped)
                (println (str "   - " field-count " fields detected"))
                (when (pos? subgrid-count)
                  (println (str "   - " subgrid-count " subgrid(s) detected")))
                (println "   - Default queries included"))
              (when (and with-hooks? (seq (:fields config)))
                (if ai?
                  (write-ai-hook! table-name columns fks patterns (:fields config)
                                  :force? force? :interactive? interactive? :model model)
                  (write-hook-stub (name table-name) (:fields config) patterns fks
                                   :force? (if (and interactive? force?)
                                             (ai/confirm! (str "  Sobrescribir hook existente de " (name table-name) "? [y/N] "))
                                             force?))))
              (println)
              (println (str "Done: " filename " -> /admin/" (name table-name)))
              (println))))))

    (catch Exception e
      (println (str "Failed to scaffold " table-name ": " (.getMessage e)))
      (.printStackTrace e))))

(defn scaffold-all
  "Scaffolds all tables. Reads the table list from the migration DDL when
   :migrations? is true or when the live DB reports no tables; otherwise from
   the live database."
  [& {:keys [conn exclude force? with-hooks? migrations? ai? interactive? model]
      :or {conn :default
           exclude []
           force? false
           with-hooks? true
           migrations? false
           ai? false
           interactive? false
           model nil}}]
  (let [mctx        (delay (schema/parse-migrations "."))
        db-tables   (get-all-tables conn)
        offline?    (or migrations?
                        (and (empty? db-tables)
                             (seq (schema/all-table-names @mctx))))
        _ (when (and offline? (not migrations?))
            (println "  [INFO] Base de datos sin tablas; usando DDL de migraciones."))
        ctx         (when offline? @mctx)
        tables      (binding [*schema-ctx* ctx] (get-all-tables conn))
        excluded-set (set (map keyword exclude))
        tables-to-scaffold (remove excluded-set tables)]

    (println (str "Found " (count tables) " tables"))
    (println (str "Scaffolding " (count tables-to-scaffold) " tables..."))
    (println)

    (doseq [table tables-to-scaffold]
      (scaffold-table table
                      :conn conn
                      :force? force?
                      :with-hooks? with-hooks?
                      :migrations? offline?
                      :ai? ai?
                      :interactive? interactive?
                      :model model))

    (println (str "Scaffolded " (count tables-to-scaffold) " entities"))
    (println)
    (println "All entity configurations created!")
    (println "Review and customize them in resources/entities/")
    (when with-hooks?
      (println (str "Hook stubs created in " (hooks-path))))))

(defn print-usage
  "Prints usage information"
  []
  (println "Scaffold - Generate entity configurations from database tables")
  (println)
  (println "Usage:")
  (println "  lein scaffold <table>              # Scaffold single table")
  (println "  lein scaffold <t1> <t2> <t3>       # Scaffold several tables (one JVM)")
  (println "  lein scaffold <table> --force      # Overwrite existing config")
  (println "  lein scaffold <table> --no-hooks   # Skip hook stub generation")
  (println "  lein scaffold --all                # Scaffold all tables")
  (println "  lein scaffold --all --exclude sessions,migrations")
  (println "  lein scaffold <table> --ai         # AI-assisted hooks (local Ollama)")
  (println "  lein scaffold --stats              # Show AI scaffold learning metrics")
  (println)
  (println "  lein scaffold tables --offline   # Scaffold tables from migration DDL (no DB)")
  (println)
  (println "Options:")
  (println "  --conn <key>        Database connection (:default, :pg, :localdb)")
  (println "  --rights [U A S]    User rights")
  (println "  --title \"Title\"     Custom title")
  (println "  --force             Overwrite existing config")
  (println "  --no-hooks          Skip hook stub generation")
  (println "  --offline           Use resources/migrations DDL instead of a live DB")
  (println "  --all               Scaffold all tables")
  (println "  --exclude a,b,c     Tables to exclude (with --all)")
  (println "  --ai                Generate hooks with a local Ollama: proposes cross-")
  (println "                      table behavior from the FK graph, asks for confirmation,")
  (println "                      and learns confirmed hooks for future runs")
  (println "  --interactive       Ask before overwriting existing files (with --force)")
  (println "  --model <name>      Ollama model to use (default qwen2.5-coder:7b)")
  (println "  --stats             Show recorded AI scaffold learning metrics")
  (println)
  (println "Examples:")
  (println "  lein scaffold libros")
  (println "  lein scaffold libros --rights [A S] --title \"Books\"")
  (println "  lein scaffold categorias --no-hooks")
  (println "  lein scaffold --all --exclude sessions,schema_migrations")
  (println "  lein scaffold libros --ai")
  (println "  lein scaffold --all --ai --force")
  (println)
  (println "What gets generated:")
  (println "  Entity EDN config in resources/entities/")
  (println (str "  Hook stub file in " (hooks-path) " (unless --no-hooks)"))
  (println "  Auto-detected fields, foreign keys, subgrids")
  (println "  AI runs: learned hooks in resources/examples/handlers/scaffold/,")
  (println "           outcomes in learning/scaffold-outcomes.jsonl")
  (println))

(defn parse-args
  "Parse lein scaffold CLI args into a plain options map (pure, testable)."
  [args]
  (let [args-vec (vec args)
        val-after (fn [flag]
                    (let [i (.indexOf ^java.util.List args-vec flag)]
                      (when (>= i 0) (get args-vec (inc i)))))]
    {:all?         (boolean (some #{"--all"} args))
     :force?       (boolean (some #{"--force"} args))
     :with-hooks?  (not (some #{"--no-hooks"} args))
     :offline?     (boolean (some #{"--offline"} args))
     :ai?          (boolean (some #{"--ai"} args))
     :interactive? (boolean (some #{"--interactive"} args))
     :stats?       (boolean (some #{"--stats"} args))
     :conn         (if-let [v (val-after "--conn")] (keyword v) :default)
     :rights       (if-let [v (val-after "--rights")] (read-string v) ["U" "A" "S"])
     :title        (val-after "--title")
     :exclude      (if-let [v (val-after "--exclude")] (str/split v #",") [])
     :model        (val-after "--model")
     :tables       (when-not (some #{"--all"} args)
                     (seq (->> args
                               (remove #(str/starts-with? % "--"))
                               (map keyword))))}))

(defn -main
  "Main entry point for scaffold command"
  [& args]
  (let [{:keys [all? force? with-hooks? offline? ai? interactive? stats?
                conn rights title exclude model tables]} (parse-args args)]
    (cond
      (or (empty? args)
          (and (empty? tables) (not all?) (not stats?)))
      (print-usage)

      stats?
      (ai/print-scaffold-metrics)

      all?
      (scaffold-all :conn conn :exclude exclude :force? force? :with-hooks? with-hooks?
                    :migrations? offline? :ai? ai? :interactive? interactive? :model model)

      (seq tables)
      (doseq [table tables]
        (scaffold-table table
                        :conn conn
                        :rights rights
                        :title title
                        :force? force?
                        :with-hooks? with-hooks?
                        :migrations? offline?
                        :ai? ai?
                        :interactive? interactive?
                        :model model)))))

(comment
  ;; Usage examples
  (scaffold-table :products)
  (scaffold-table :users :rights ["A" "S"] :title "User Management")
  (scaffold-all)
  (scaffold-all :exclude [:sessions :schema_migrations])

  ;; Test introspection
  (get-all-tables :default)
  (get-table-columns :users :default)
  (get-foreign-keys :orders :default))
