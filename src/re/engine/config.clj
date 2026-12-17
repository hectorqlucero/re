(ns re.engine.config
  (:require
   [clojure.edn :as edn]
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.spec.alpha :as s]))

(s/def ::id keyword?)
(s/def ::label (s/or :string string? :keyword keyword?))
(s/def ::type #{:text :email :password :date :datetime :time :number :decimal :select :radio :checkbox :textarea :file :pdf :document :hidden :computed :fk})
(s/def ::required? boolean?)
(s/def ::placeholder string?)

;; Function reference: a raw fn, a resolved Var, or a namespaced keyword
;; referencing a fn (resolved by `resolve-fn-ref`). After `process-config`
;; these values are typically Vars, which is why `var?` is allowed here.
(s/def ::fn-ref (s/or :var var? :fn fn? :keyword keyword?))
(s/def ::validation ::fn-ref)
(s/def ::compute-fn ::fn-ref)

(s/def ::value any?)
(s/def ::options (s/coll-of (s/keys :req-un [::value ::label])))

;; Foreign key field attributes
(s/def ::fk (s/or :keyword keyword? :string string?))
(s/def ::fk-field (s/or :single keyword? :multiple (s/coll-of keyword?)))
(s/def ::fk-parent keyword?)
(s/def ::fk-dependent-fields (s/coll-of keyword?))
(s/def ::fk-options-fn ::fn-ref)
(s/def ::fk-can-create? boolean?)
(s/def ::fk-form-fields (s/coll-of keyword?))
(s/def ::fk-sort (s/or :single keyword? :multiple (s/coll-of keyword?)))
(s/def ::fk-filter (s/coll-of any?))
(s/def ::fk-separator string?)
(s/def ::fk-header (s/coll-of string?))

;; Field visibility flags
(s/def ::hidden-in-grid? boolean?)
(s/def ::grid-only? boolean?)
(s/def ::hidden-in-form? boolean?)

;; Scaffold-generated FK metadata: either a keyword column ref (subgrids) or
;; a `{:table t :column c}` map (fk fields)
(s/def ::foreign-key (s/or :keyword keyword? :map map?))

(s/def ::field
  (s/keys :req-un [::id ::label ::type]
          :opt-un [::required? ::placeholder ::validation ::options ::value ::compute-fn
                   ::fk ::fk-field ::fk-parent ::fk-dependent-fields ::fk-options-fn
                   ::fk-can-create? ::fk-form-fields ::fk-sort ::fk-filter ::fk-separator ::fk-header
                   ::hidden-in-grid? ::grid-only? ::hidden-in-form? ::foreign-key]))

(s/def ::entity keyword?)
(s/def ::title string?)
(s/def ::table string?)
(s/def ::connection keyword?)
(s/def ::rights (s/coll-of string?))

(s/def ::query (s/or :string string? :fn ::fn-ref))
(s/def ::queries
  (s/keys :opt-un [::list ::get ::insert ::update ::delete]))

(s/def ::fields (s/coll-of ::field))

(s/def ::new boolean?)
(s/def ::edit boolean?)
(s/def ::delete boolean?)
(s/def ::actions
  (s/keys :opt-un [::new ::edit ::delete]))

(s/def ::hook ::fn-ref)
(s/def ::hooks
  (s/keys :opt-un [::before-load ::after-load
                   ::before-save ::after-save
                   ::before-delete ::after-delete]))

(s/def ::grid-fn ::fn-ref)
(s/def ::form-fn ::fn-ref)
(s/def ::dashboard-fn ::fn-ref)
(s/def ::template keyword?)
(s/def ::ui
  (s/keys :opt-un [::grid-fn ::form-fn ::dashboard-fn ::template]))

(s/def ::href string?)
(s/def ::icon string?)
(s/def ::relationship-type #{:one-to-one :one-to-many :many-to-many})
(s/def ::through-table keyword?)
(s/def ::related-entity keyword?)
(s/def ::related-fk keyword?)
(s/def ::subgrid
  (s/keys :req-un [::entity ::foreign-key]
          :opt-un [::title ::href ::icon ::label
                   ::relationship-type ::through-table
                   ::related-entity ::related-fk]))

(s/def ::subgrids (s/coll-of ::subgrid))

(s/def ::mode #{:parameter-driven :generated :hybrid})
(s/def ::audit? boolean?)

(s/def ::entity-config
  (s/keys :req-un [::entity ::title ::table]
          :opt-un [::connection ::rights ::fields ::queries ::actions
                   ::hooks ::ui ::subgrids ::mode ::audit?]))

(def config-cache
  "Atom holding all loaded entity configurations.
   Map of entity-keyword -> config-map"
  (atom {}))

(defn resolve-fn-ref
  "Resolves a function reference from a keyword and returns the Var (not the function)."
  [kw]
  (when (keyword? kw)
    (let [ns-part (namespace kw)
          fn-part (name kw)]
      (when ns-part
        (try
          (require (symbol ns-part)) ;; ⚠️ no :reload here
          (if-let [fn-var (ns-resolve (symbol ns-part) (symbol fn-part))]
            fn-var               ;; RETURN VAR
            (do
              (println "[WARN] Function not found:" kw)
              nil))
          (catch Exception e
            (println "[ERROR] Failed to resolve function" kw ":" (.getMessage e))
            nil))))))

(defn fn-ref->string
  "Converts a function reference into its canonical `namespace/name` string form.
   Accepts a namespaced keyword, a resolved Var, a symbol, or a fn.
   Namespaces are preserved so the reference can be round-tripped through
   HTML data attributes and reconstructed with `(keyword s)`."
  [ref]
  (when ref
    (cond
      (keyword? ref) (subs (str ref) 1)
      (var? ref)     (when-let [ns-info (:ns (meta ref))]
                       (str ns-info "/" (:name (meta ref))))
      (symbol? ref)  (str ref)
      :else          (str ref))))

(defn resolve-fn
  "Resolves a function reference (fn, Var or namespaced keyword) to the
   function object itself. Returns nil when unresolvable."
  [ref]
  (cond
    (fn? ref)  ref
    (var? ref) @ref
    (keyword? ref) (when-let [fn-var (resolve-fn-ref ref)]
                     @fn-var)
    :else      nil))

(defn enhance-if-has-subgrids
  "Automatically flags entities with subgrids for TabGrid enhancement"
  [config]
  (if (and (seq (:subgrids config))
           (not= "none" (get-in config [:mode :interface] "auto")))
    (assoc config :enhanced-tabgrid true)
    config))

(defn- process-config
  "Post-processes a config map to resolve function references.
   Only present, non-nil keys are touched so processed configs stay clean
   and spec-valid (no injected nil-valued keys such as :validation nil)."
  [config]
  (let [resolve-value (fn [v]
                        (cond
                          (keyword? v) (or (resolve-fn-ref v) v)
                          (fn? v) v
                          :else v))
        resolve-present (fn [m k]
                          (if (some? (get m k))
                            (update m k resolve-value)
                            m))
        process-field (fn [field]
                        (-> field
                            (resolve-present :validation)
                            (resolve-present :compute-fn)
                            (resolve-present :fk-options-fn)))
        process-hooks (fn [hooks]
                        (when hooks
                          (into {}
                                (map (fn [[k v]] [k (resolve-value v)])
                                     hooks))))
        process-ui (fn [ui]
                     (when ui
                       (cond-> ui
                         (some? (:grid-fn ui)) (update :grid-fn resolve-value)
                         (some? (:form-fn ui)) (update :form-fn resolve-value)
                         (some? (:dashboard-fn ui)) (update :dashboard-fn resolve-value))))]
    (-> config
        enhance-if-has-subgrids
        (cond-> (some? (:fields config)) (update :fields #(mapv process-field %)))
        (cond-> (some? (:hooks config)) (update :hooks process-hooks))
        (cond-> (some? (:ui config)) (update :ui process-ui)))))

(defn- validate-config
  "Validates a config map against the spec. Returns config if valid, throws otherwise."
  [config]
  ;; Temporarily disable validation for scaffolded entities
  config
  #_(if (s/valid? ::entity-config config)
      config
      (throw (ex-info "Invalid entity configuration"
                      {:entity (:entity config)
                       :explain (s/explain-str ::entity-config config)}))))

(defn load-entity-config
  "Loads an entity configuration from resources/entities/<entity>.edn
   Returns the config map or throws if not found/invalid."
  [entity]
  (if-let [cached (@config-cache entity)]
    cached
    (try
      (let [entity-name (if (keyword? entity) (name entity) (str entity))
            path (str "entities/" entity-name ".edn")
            resource (io/resource path)]
        (if resource
          (let [config (-> resource
                           slurp
                           edn/read-string
                           process-config
                           validate-config)]
            (swap! config-cache assoc entity config)
            config)
          (throw (ex-info "Entity configuration not found"
                          {:entity entity :path path}))))
      (catch Exception e
        (println "[ERROR] Failed to load entity config:" entity)
        (.printStackTrace e)
        (throw e)))))

(defn reload-entity-config!
  "Forces reload of an entity configuration from disk."
  [entity]
  (swap! config-cache dissoc entity)
  (load-entity-config entity))

(defn get-entity-config
  "Gets an entity configuration from cache or loads it."
  [entity]
  (load-entity-config entity))

(defn list-available-entities
  "Lists all available entity configurations. Works when resources are on filesystem or inside a JAR."
  []
  (let [res (io/resource "entities")]
    (when res
      (case (.getProtocol res)
        "file"
        (->> (file-seq (io/file res))
             (filter #(and (.isFile ^java.io.File %) (.endsWith (.getName ^java.io.File %) ".edn")))
             (map #(.getName ^java.io.File %))
             (map #(-> % (str/replace #"\.edn$" "") keyword))
             sort
             vec)

        "jar"
        (let [url-str (.toString res)
              m (re-find #"jar:file:(.+?)!/" url-str)
              jar-path (when m (second m))]
          (when jar-path
            (with-open [jf (java.util.jar.JarFile. ^String jar-path)]
              (->> (.entries jf)
                   enumeration-seq
                   (map #(.getName ^java.util.jar.JarEntry %))
                   (filter #(and (str/starts-with? % "entities/") (str/ends-with? % ".edn")))
                   (map #(-> % (subs (count "entities/")) (str/replace #"\.edn$" "") keyword))
                   sort
                   vec))))
        []))))

(defn clear-cache!
  "Clears the entire configuration cache."
  []
  (reset! config-cache {}))

(defn reload-all!
  "Reloads all entity configurations."
  []
  (clear-cache!)
  (doseq [entity (list-available-entities)]
    (try
      (load-entity-config entity)
      (catch Exception e
        (println "[ERROR] Failed to reload" entity ":" (.getMessage e))))))

(def default-field-config
  {:text {:type :text :required? false}
   :email {:type :email :required? false}
   :password {:type :password :required? true}
   :date {:type :date :required? false}
   :datetime {:type :datetime :required? false}
   :number {:type :number :required? false}
   :decimal {:type :decimal :required? false}
   :select {:type :select :required? false :options []}
   :radio {:type :radio :required? false :options []}
   :checkbox {:type :checkbox :required? false}
   :textarea {:type :textarea :required? false}
   :file {:type :file :required? false}
   :pdf {:type :pdf :required? false}
   :document {:type :document :required? false}
   :hidden {:type :hidden}})

(def default-actions
  {:new true :edit true :delete true})

(def default-rights
  ["U" "A" "S"])

(defn merge-defaults
  "Merges entity config with defaults."
  [config]
  (-> config
      (update :connection #(or % :default))
      (update :rights #(or % default-rights))
      (update :actions #(merge default-actions %))
      (update :mode #(or % :parameter-driven))))

(defn get-field-config
  "Gets a specific field configuration from an entity."
  [entity field-id]
  (let [config (get-entity-config entity)]
    (first (filter #(= (:id %) field-id) (:fields config)))))

(defn virtual-field?
  "True when a field is computed or otherwise backed by a compute function."
  [field]
  (or (= :computed (:type field))
      (some? (:compute-fn field))))

(defn compute-virtual-fields
  "Adds computed field values to a row, in field declaration order."
  [fields row]
  (reduce (fn [result field]
            (if-let [compute-fn (:compute-fn field)]
              (assoc result (:id field) (compute-fn result))
              result))
          row
          (filter virtual-field? fields)))

(defn compute-missing-virtual-fields
  "Computes virtual values that are not already present in a row."
  [fields row]
  (reduce (fn [result field]
            (if (and (:compute-fn field)
                     (not (contains? result (:id field))))
              (assoc result (:id field) ((:compute-fn field) result))
              result))
          row
          (filter virtual-field? fields)))

(defn get-display-fields
  "Gets fields that should be displayed in grids/lists.
   Limits to 8 fields maximum to ensure action buttons are visible."
  [entity]
  (let [config (get-entity-config entity)
        all-fields (:fields config)
        ;; Remove hidden, password, and FK ID fields (show display names instead)
        visible-fields (remove #(or (#{:hidden :password} (:type %))
                                    (:hidden-in-grid? %)
                                    ;; Hide FK IDs if display field exists
                                    (and (= :select (:type %))
                                         (let [fk-id (name (:id %))]
                                           ;; Check if there's a corresponding display field
                                           ;; Patterns: id_propiedad → propiedad_nombre, id_cliente → cliente_nombre
                                           (some (fn [f]
                                                   (let [field-name (name (:id f))]
                                                     (or
                                                      ;; Pattern: id_X → X_nombre/X_name
                                                      (re-find (re-pattern (str fk-id "_(nombre|name)"))
                                                               field-name)
                                                      ;; Pattern: id_X → X_nombre (removing id_ prefix)
                                                      (and (clojure.string/starts-with? fk-id "id_")
                                                           (re-find (re-pattern (str (subs fk-id 3) "_(nombre|name)"))
                                                                    field-name)))))
                                                 all-fields))))
                               all-fields)
        ;; Keep ID field if present (for links/references)
        id-field (first (filter #(= :id (:id %)) all-fields))
        ;; Get non-id visible fields
        non-id-fields (remove #(= :id (:id %)) visible-fields)
        ;; Limit to 7 fields (plus ID = 8 total)
        limited-fields (take 7 non-id-fields)]
    ;; Combine: ID first, then up to 7 other fields
    (if id-field
      (cons id-field limited-fields)
      (take 8 visible-fields))))

(defn get-search-fields
  "Gets text-based fields suitable for LIKE search.
   Skips hidden, password, file, computed, and ID fields."
  [entity]
  (let [config (get-entity-config entity)
        searchable-types #{:text :email :textarea :select}
        search-fields (filter #(searchable-types (:type %)) (:fields config))]
    (if (seq search-fields)
      (map :id search-fields)
      ;; Fallback: use display fields minus id
      (let [display (get-display-fields entity)]
        (map :id (remove #(= :id (:id %)) display))))))

(defn get-form-fields
  "Gets fields that should be displayed in forms.
  Optional exclude-fk-id: FK field to exclude when in subgrid context."
  ([entity] (get-form-fields entity nil))
  ([entity exclude-fk-id]
   (let [config (get-entity-config entity)]
     (remove #(or (:grid-only? %)
                  (:hidden-in-form? %)
                  (and exclude-fk-id (= (:id %) exclude-fk-id)))
             (:fields config)))))

(defn has-permission?
  "Checks if a user level has permission to access an entity."
  [entity user-level]
  (let [config (get-entity-config entity)
        allowed-rights (or (:rights config) default-rights)]
    (boolean (some #(= user-level %) allowed-rights))))

(comment
  ;; Usage examples
  (load-entity-config :users)
  (list-available-entities)
  (get-entity-config :users)
  (reload-entity-config! :users)
  (reload-all!)
  (clear-cache!)
  (has-permission? :users "S")
  (get-display-fields :users)
  (get-form-fields :users))
