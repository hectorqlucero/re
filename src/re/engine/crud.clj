(ns re.engine.crud
  (:require
   [clojure.string :as str]
   [re.engine.config :as config]
   [re.engine.query :as query]
   [re.models.crud :as crud]
   [re.i18n.core :as i18n]))

(defn- execute-hook
  "Executes a hook function or Var if it exists."
  [hook-fn data & args]
  (cond
    (var? hook-fn) (apply @hook-fn data args) ; Dereference Var and call
    (fn? hook-fn) (apply hook-fn data args)   ; Call function directly
    :else data))

(defn- field-label-str
  "Resolves a field label to a display string (translates i18n keyword labels)."
  [field]
  (if (keyword? (:label field))
    (i18n/tr (:label field))
    (:label field)))

(defn- validator-error-msg
  "Builds the error message for a custom validator result.
   Supported validator return values:
     - nil / false ................. invalid, generic :validation/invalid-data message
     - a non-empty string .......... invalid, message is the string itself
     - a map with :message/:error ... invalid; a keyword value is an i18n key,
                                      a string value is used verbatim
     - a map with :message-key/:error-key plus :params ... invalid, translated
                                      via i18n (:params is the interpolation map)
     - any other truthy value ........ valid (no error)
   Returns the message string or nil when valid."
  [result label]
  (cond
    (or (nil? result) (false? result))
    (i18n/tr :validation/invalid-data {:field label})

    (string? result)
    (when (seq (str/trim result)) result)

    (map? result)
    (when-let [msg (or (:message result) (:message-key result)
                       (:error result) (:error-key result))]
      (let [params (or (:params result) {})]
        (if (keyword? msg)
          (i18n/tr msg params)
          (str msg))))

    :else nil))

(defn validate-fields
  "Validates form data against entity field definitions."
  [entity data]
  (let [config (config/get-entity-config entity)
        fields (:fields config)
        file-types #{:file :pdf :document}
        is-update? (boolean (:id data))
        errors (atom [])]

    ;; Check required fields
    (doseq [field fields]
      (when (:required? field)
        (let [field-id (:id field)
              value (get data field-id)]
          (when (and (or (nil? value) (and (string? value) (empty? value)))
                     ;; File fields: skip required check on updates — existing value preserved in DB
                     (not (and is-update? (file-types (:type field)))))
            (swap! errors conj
                   {:field field-id
                    :message (i18n/tr :validation/required {:field (field-label-str field)})})))))

    ;; Execute custom validators
    (doseq [field fields]
      (when-let [validator (:validation field)]
        (let [field-id (:id field)
              value (get data field-id)]
          (try
            (let [result (validator value data)
                  error-msg (validator-error-msg result (field-label-str field))]
              (when error-msg
                (swap! errors conj {:field field-id :message error-msg})))
            (catch Exception e
              (swap! errors conj
                     {:field field-id
                      :message (.getMessage e)}))))))

    (if (empty? @errors)
      {:valid? true :data data}
      {:valid? false :errors @errors})))

(defn- compute-fields
  "Computes configured virtual fields using numeric form inputs as numbers."
  [entity data]
  (let [fields (:fields (config/get-entity-config entity))
        numeric-data (reduce (fn [result field]
                               (let [field-id (:id field)
                                     value (get result field-id)]
                                 (if (and (#{:number :decimal} (:type field))
                                          (string? value)
                                          (not (str/blank? value)))
                                   (try
                                     (update result field-id bigdec)
                                     (catch NumberFormatException _ result))
                                   result)))
                             data
                             fields)
        computed-data (config/compute-virtual-fields fields numeric-data)
        virtual-ids (map :id (filter config/virtual-field? fields))]
    (merge data (select-keys computed-data virtual-ids))))

(defn- apply-defaults
  "Applies default values from field config to data if not present."
  [entity data]
  (let [config (config/get-entity-config entity)
        fields (:fields config)
        result (reduce
                (fn [acc field]
                  (let [field-id (:id field)
                        default-value (:value field)
                        current-value (get acc field-id)
                        checkbox? (= :checkbox (:type field))]
                    (if checkbox?
                      (if (nil? current-value)
                        (if-let [off-value (-> field :options second :value)]
                          (assoc acc field-id off-value)
                          acc)
                        acc)
                      (let [should-apply (and default-value
                                              (or (nil? current-value)
                                                  (and (string? current-value)
                                                       (empty? current-value))))]
                        (if should-apply
                          (assoc acc field-id default-value)
                          acc)))))
                data
                fields)]
    result))

(defn- normalize-form-keys
  "Converts top-level string keys to keywords (existing keywords left untouched).
   Form params arrive string-keyed over HTTP; the validation/compute/defaults
   pipeline expects keyword keys, so normalize here once for every entity."
  [data]
  (if (map? data)
    (into {}
          (map (fn [[k v]] [(if (keyword? k) k (keyword k)) v]))
          data)
    data))

(defn- prepare-data
  "Prepares data for save - computes fields, runs validation."
  [entity data]
  (let [data (->> data normalize-form-keys (compute-fields entity))
        data (apply-defaults entity data)
        validation (validate-fields entity data)]
    (if (:valid? validation)
      {:success true :data (:data validation)}
      {:success false :errors (:errors validation)})))

(defn- has-audit-fields?
  "Checks if a table has audit fields (created_by, created_at, modified_by, modified_at)."
  [table connection]
  (try
    (let [columns (crud/get-table-columns (name table) :conn connection)
          column-names (set columns)]
      (and (contains? column-names :created_by)
           (contains? column-names :created_at)
           (contains? column-names :modified_by)
           (contains? column-names :modified_at)))
    (catch Exception _
      false)))

(defn save-record
  "Saves a record (create or update based on presence of :id).
   
   Options:
   - :conn - Database connection key
   - :skip-hooks? - Skip before/after save hooks
   - :skip-validation? - Skip field validation
   - :user-id - User ID for audit fields (automatically added if entity has audit fields)"
  [entity data & [opts]]
  (let [config (config/get-entity-config entity)
        hooks (:hooks config)
        connection (or (:conn opts) (:connection config) :default)
        table (:table config)
        user-id (or (:user-id opts) :anonymous)  ; Default to :anonymous if not provided
        ;; Execute before-save hook
        data (if (and (not (:skip-hooks? opts))
                      (:before-save hooks))
               (execute-hook (:before-save hooks) data)
               data)
        ;; Validate and prepare data
        prepared (if (:skip-validation? opts)
                   {:success true
                    :data (compute-fields entity (normalize-form-keys data))}
                   (prepare-data entity data))]
    (if (:success prepared)
      (let [clean-data (:data prepared)
            is-new-record? (zero? (crud/crud-fix-id (:id clean-data)))

            ;; Add audit fields if the table has them
            enhanced-data (if (has-audit-fields? table connection)
                            (-> clean-data
                                ;; Add creation fields for new records
                                (cond-> is-new-record?
                                  (assoc :created_by user-id
                                         :created_at (java.time.Instant/now)))
                                ;; Always add modification fields
                                (assoc :modified_by user-id
                                       :modified_at (java.time.Instant/now)))
                            clean-data)
            ;; Computed fields are display values, not database columns.
            virtual-field-ids (map :id (filter config/virtual-field? (:fields config)))
            persisted-data (apply dissoc enhanced-data virtual-field-ids)
            result (crud/build-form-save persisted-data table :conn connection)
            ;; Execute after-save hook
            _ (when (and result
                         (not (:skip-hooks? opts))
                         (:after-save hooks))
                (execute-hook (:after-save hooks) enhanced-data result))]
        {:success result
         :data enhanced-data})
      ;; Validation failed
      prepared)))

(defn delete-record
  "Deletes a record by ID.
   
   Options:
   - :conn - Database connection key
   - :skip-hooks? - Skip before/after delete hooks"
  [entity id & [opts]]
  (let [config (config/get-entity-config entity)
        hooks (:hooks config)
        connection (or (:conn opts) (:connection config) :default)
        table (:table config)
        file-types #{:file :pdf :document}
        file-fields (map :id (filter #(file-types (:type %)) (:fields config)))
        ;; Fila previa al borrado: se pasa a los hooks de delete para que
        ;; puedan resincronizar datos dependientes (p. ej. stock).
        row (first (crud/Query [(str "SELECT * FROM " table " WHERE id = ?") id]
                               :conn connection))]
    (when (and (not (:skip-hooks? opts))
               (:before-delete hooks))
      (execute-hook (:before-delete hooks) id row))

    (let [result (try
                   (crud/build-form-delete table id :conn connection
                                           :file-fields (vec file-fields))
                   (catch Exception e
                     (println "[ERROR] delete-record failed:" (.getMessage e))
                     {:success false :error (.getMessage e)}))
          success? (or (= true result) (:success result))]

      (when success?
        ;; Clean up child entity orphaned files and M:M junction rows
        (try
          (doseq [subgrid (:subgrids config)]
            (let [child-entity (:entity subgrid)
                  child-fk (:foreign-key subgrid)
                  child-cfg (try (config/get-entity-config child-entity)
                                 (catch Exception _ nil))
                  child-file-fields (when child-cfg
                                      (map :id (filter #(file-types (:type %)) (:fields child-cfg))))]
              ;; Clean up child entity files (1:M and 1:1 only — skip M:M)
              (when (and (seq child-file-fields)
                         (not= (:relationship-type subgrid) :many-to-many))
                (doseq [ff child-file-fields]
                  (let [rows (crud/Query [(str "SELECT " (name ff) " FROM " (:table child-cfg)
                                               " WHERE " (name child-fk) " = ?") id]
                                         :conn connection)]
                    (doseq [row rows]
                      (when-let [fname (get row ff)]
                        (crud/safe-delete-upload! fname))))))
              ;; Clean up M:M junction rows
              (when (= (:relationship-type subgrid) :many-to-many)
                (let [through-table (or (:through-table subgrid) child-entity)
                      through-cfg  (try (config/get-entity-config through-table)
                                        (catch Exception _ nil))
                      through-table-name (or (:table through-cfg) (name through-table))]
                  (when through-table-name
                    (crud/Delete through-table-name
                                 [(str (name child-fk) " = ?") id]
                                 :conn connection))))))
          (catch Exception e
            (println "[WARN] Error cleaning up child entities:" (.getMessage e)))))

      (when (and success?
                 (not (:skip-hooks? opts))
                 (:after-delete hooks))
        (execute-hook (:after-delete hooks) id row result))

      (if (map? result)
        result
        {:success result}))))

(defn save-batch
  "Saves multiple records in a batch.
   Returns {:success count :errors [...]}"
  [entity records & [opts]]
  (let [results (map #(save-record entity % opts) records)
        successes (filter :success results)
        failures (remove :success results)]
    {:success (count successes)
     :failed (count failures)
     :errors (map :errors failures)}))

(defn delete-batch
  "Deletes multiple records by IDs.
   Returns {:success count :errors [...]}"
  [entity ids & [opts]]
  (let [results (map #(delete-record entity % opts) ids)
        successes (filter :success results)
        failures (remove :success results)]
    {:success (count successes)
     :failed (count failures)}))

(defn soft-delete
  "Soft deletes a record by setting a deleted flag instead of removing it.
   Requires entity to have a :deleted_at or :deleted field."
  [entity id & [opts]]
  (let [config (config/get-entity-config entity)
        table (:table config)
        connection (or (:conn opts) (:connection config) :default)

        ;; Try to update deleted_at or deleted field
        sql (str "UPDATE " table " SET deleted_at = NOW() WHERE id = ?")
        result (try
                 (crud/Query [sql id] :conn connection)
                 true
                 (catch Exception _
                   ;; Try boolean deleted field
                   (try
                     (let [sql2 (str "UPDATE " table " SET deleted = TRUE WHERE id = ?")]
                       (crud/Query [sql2 id] :conn connection)
                       true)
                     (catch Exception e
                       (println "[ERROR] Soft delete failed:" (.getMessage e))
                       false))))]
    {:success result}))

(defn record-exists?
  "Checks if a record exists by ID."
  [entity id]
  (try
    (let [record (query/get-record entity id)]
      (boolean record))
    (catch Exception _
      false)))

(defn count-records
  "Counts total records for an entity."
  [entity & [opts]]
  (let [config (config/get-entity-config entity)
        table (:table config)
        connection (or (:conn opts) (:connection config) :default)
        sql (str "SELECT COUNT(*) as count FROM " table)
        result (crud/Query sql :conn connection)]
    (:count (first result))))

(comment
  ;; Usage examples
  (save-record :users {:lastname "Doe" :firstname "John" :username "john@example.com"})
  (save-record :users {:id 1 :lastname "Smith"})
  (delete-record :users 1)
  (soft-delete :users 1)
  (record-exists? :users 1)
  (count-records :users)
  (save-batch :users [{:lastname "A"} {:lastname "B"}])
  (delete-batch :users [1 2 3]))
