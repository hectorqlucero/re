(ns re.engine.render
  (:require
   [re.engine.config :as config]
   [re.models.grid :as grid]
   [re.models.form :as form]
   [re.models.crud :as crud]
   [re.i18n.core :as i18n]
   [clojure.string :as str]))

(defn resolve-label
  "Resolves a label: if it's a keyword, translates via i18n; if string, returns as-is."
  [label]
  (if (keyword? label)
    (i18n/tr label)
    label))

(defn resolve-title
  "Resolves an entity title: if keyword, translates; if string, returns as-is."
  [title]
  (resolve-label title))

(defn- pad-right
  "Left-aligns s in a column of width w by right-padding with spaces.
   Non-negative loops make negative padding a no-op."
  [s w]
  (let [s (str s)]
    (if (<= (count s) w)
      (str s (apply str (repeat (- w (count s)) " ")))
      s)))

(defn fk-options
  "Builds FK <select> options: empty placeholder, optional non-selectable header,
   and one entry per referenced row.

   When BOTH :fk-field has multiple columns AND header (vector of column labels)
   is provided:
   - a disabled header option (e.g. \"Producto — Stock\") is inserted after the
     placeholder (value \"__fk_header__\", :header true);
   - every option gains a :cells vector with the raw per-column values (plus the
     header option carries the column labels), so the frontend can render a real
     table (the `fk-table-select` component) instead of padded monospace text;
   - a padded, monospace-aligned :label is still produced for backward
     compatibility with plain <select> rendering and older clients.

   When :fk-header is provided but :fk-field has only ONE column:
   - a disabled header option with the single header label is inserted
     (value \"__fk_header__\", :header true), rendered as a non-selectable
     option in the standard <select>.

   Returns the option maps consumed by form/build-field and /api/fk-options."
  [rows fk-fields separator header placeholder]
  (let [cols (vec fk-fields)
        col-count (count cols)
        header (when (and header (seq header)) (mapv str header))
        widths (when (and header (> col-count 1))
                 (mapv (fn [i]
                         (max (count (nth header i ""))
                              (apply max 0 (map #(count (str (get % (nth cols i) ""))) rows))))
                       (range col-count)))
        fmt (fn [cells]
              (if widths
                (str/join (or separator " — ")
                          (map (fn [cell i] (pad-right cell (nth widths i)))
                               cells (range col-count)))
                (str/join (or separator " — ") cells)))]
    (cond-> [{:value "" :label placeholder}]
      header (conj {:value "__fk_header__" :label (fmt header)
                    :disabled true :header true :cells (vec header)})
      true (into (map (fn [row]
                        (let [cells (mapv #(str (get row % "")) cols)]
                          (cond-> {:value (str (:id row))
                                   :label (fmt cells)}
                            (and header (> col-count 1)) (assoc :cells cells))))
                      rows)))))

(defn aligned-fk-header?
  "True when a FK field should render its select as a table dropdown.
   Triggered by :fk-header being defined on a sequential :fk-field
   (single or multi-column)."
  [field]
  (let [f (:fk-field field)]
    (boolean (and (:fk-header field)
                  (sequential? f)
                  (seq f)))))

(defn- load-fk-options
  "Enhanced FK options with sorting, filtering, and parameter binding.
   Completely replaces entity query system for FK fields."
  [fk-entity fk-fields separator & {:keys [sort-by filter-field filter-value fk-header]}]
  (try
    ;; Build WHERE clause with parameter binding
    (let [where-clause (when (and filter-field filter-value)
                         (str "WHERE " (name filter-field) " = ?"))

          ;; Build ORDER BY clause for sorting
          order-by (when sort-by
                     (str "ORDER BY "
                          (clojure.string/join ", "
                                               (map name
                                                    (if (sequential? sort-by) sort-by [sort-by])))))

          ;; Complete SQL replacement
          sql (str "SELECT id, "
                   (clojure.string/join ", " (map name fk-fields))
                   " FROM "
                   (name fk-entity)
                   " "
                   where-clause
                   " "
                   order-by)

          ;; Parameter binding for SQL injection protection
          sql-params (if (and filter-field filter-value)
                       [sql filter-value]
                       [sql])

          ;; Execute with raw CRUD Query
          rows (crud/Query crud/db sql-params)]

      (fk-options rows fk-fields separator fk-header
                  (str "-- " (i18n/tr :common/select) " --")))
    (catch Exception e
      (println "[WARN] Could not load enhanced FK options for" fk-entity ":" (.getMessage e))
      [{:value "" :label (str "-- " (i18n/tr :common/select) " --")}])))

(defn- populate-fk-options
  "Enhanced population with optional sort/filter parameters.
   Safely handles nil filter parameters."
  [field]
  (if (and (= :fk (:type field))
           (or (nil? (:options field))
               (and (coll? (:options field)) (empty? (:options field)))))

    (let [fk-entity (:fk field)
          fk-fields (:fk-field field)
          separator (:fk-separator field)
          sort-by (:fk-sort field)
          filter-pair (:fk-filter field)
          ;; Safe parameter extraction with nil checks
          filter-field (when (and filter-pair (sequential? filter-pair)) (first filter-pair))
          filter-value (when (and filter-pair (sequential? filter-pair)) (second filter-pair))]

      (if fk-entity
        (assoc field :options (load-fk-options
                               fk-entity
                               fk-fields
                               separator
                               :sort-by sort-by
                               :filter-field filter-field
                               :filter-value filter-value
                               :fk-header (:fk-header field)))
        field))

    field))

(defn- resolve-options
  [options]
  (cond
    (vector? options)
    (mapv (fn [opt]
            (update opt :label #(if (keyword? %) (i18n/tr %) %)))
          options)
    (nil? options) []
    (keyword? options)
    (let [ns-str (namespace options)
          name-str (name options)]
      (try
        (let [fn-sym (symbol ns-str name-str)
              fn-var (requiring-resolve fn-sym)]
          (if (and fn-var (fn? (var-get fn-var)))
            ((var-get fn-var))
            (do
              (println "[WARN] Could not resolve options function:" fn-sym)
              [])))
        (catch Exception e
          (println "[WARN] Exception resolving options for" options ":" (.getMessage e))
          [])))
    :else []))

(defn- wrap-field-error
  "Wraps a rendered form field element with an inline Bootstrap error message."
  [element message]
  (if (seq (str message))
    [:div
     element
     [:div.invalid-feedback.d-block message]]
    element))

(defn- render-field
  "Renders a single form field based on its configuration.
   Accepts an optional `errors` map (field-id keyword => message string)."
  ([field row]
   (render-field field row nil))
  ([field row errors]
   (let [fk-field? (= :fk (:type field))
         populated-field (if fk-field? (populate-fk-options field) field)
         populated-field (if (config/virtual-field? populated-field)
                           (assoc populated-field :type :computed)
                           populated-field)
         {:keys [id type required? placeholder options value]} populated-field
         label (resolve-label (:label populated-field))
         placeholder (if (keyword? placeholder) (i18n/tr placeholder) placeholder)
         field-value (or (get row id) value "")
         field-error (get errors id)
         resolved-options (if fk-field? options (resolve-options options))]
     (wrap-field-error
      (case type
        :hidden
        (form/build-field {:type "hidden"
                           :id (name id)
                           :name (name id)
                           :value field-value})

        :text
        (form/build-field {:label label
                           :type "text"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :placeholder (or placeholder (str label "..."))
                           :value field-value})

        :email
        (form/build-field {:label label
                           :type "email"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :placeholder (or placeholder (str label "..."))
                           :value field-value})

        :password
        (form/build-field {:label label
                           :type "password"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :placeholder (or placeholder (str label "..."))
                           :value field-value})

        :date
        (form/build-field {:label label
                           :type "date"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :value field-value})

        :time
        (form/build-field {:label label
                           :type "time"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :value field-value})

        :datetime
        (form/build-field {:label label
                           :type "datetime-local"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :value field-value})

        :number
        (form/build-field {:label label
                           :type "number"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :placeholder (or placeholder "0")
                           :value field-value})

        :decimal
        (form/build-field {:label label
                           :type "number"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :step "0.01"
                           :placeholder (or placeholder "0.00")
                           :value field-value})

        :textarea
        (form/build-field {:label label
                           :type "textarea"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :placeholder (or placeholder (str label "..."))
                           :value field-value})

        :select
        (form/build-field {:label label
                           :type "select"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :value (str field-value)  ;; Convert to string to match option values
                           :options resolved-options})

        :fk
        ;; Foreign key select with dependent select and create support
        (form/build-field {:label label
                           :type "select"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :value (str field-value)
                           :options resolved-options
                           :fk-parent (:fk-parent field)
                           :fk-entity (:fk field)
                           :fk-field-id (:id field)
                           :fk-dependent-fields (:fk-dependent-fields field)
                           :fk-options-fn (:fk-options-fn field)
                           :fk-can-create (:fk-can-create? field)
                           :fk-aligned? (aligned-fk-header? field)
                           :fk-separator (or (:fk-separator field) " — ")
                           :fk-form-fields (or (:fk-form-fields field) (:fk-field field))})

        :radio
        (form/build-field {:label label
                           :type "radio"
                           :name (name id)
                           :value field-value
                           :options resolved-options})

        :checkbox
        (let [checked-value (or (-> options first :value) value)]
          (form/build-field {:label label
                             :type "checkbox"
                             :id (name id)
                             :name (name id)
                             :checked-value checked-value
                             :value field-value}))

        (:file :pdf :document)
        ;; File input with preview (type-appropriate accept and preview)
        (let [filename (cond
                         ;; Hiccup img vector case: extract src
                         (and (vector? field-value)
                              (keyword? (first field-value))
                              (= (first field-value) :img))
                         (when-let [attrs (second field-value)]
                           (when-let [src (:src attrs)]
                             (-> src
                                 (clojure.string/split #"\?")
                                 first
                                 (clojure.string/replace (:path crud/config) ""))))

                         ;; Old HTML string case: parse src from img tag
                         (and (string? field-value) (re-find #"^<img" field-value))
                         (when-let [match (re-find #"src='([^']+)'" field-value)]
                           (-> (second match)
                               (clojure.string/split #"\?")
                               first
                               (clojure.string/replace (:path crud/config) "")))

                         ;; Plain filename string
                         :else field-value)
              is-image? (= type :file)
              accept-str (case type
                           :file "image/*"
                           :pdf ".pdf"
                           :document ".doc,.docx,.txt,.odt"
                           "image/*")]
          [:div.mb-3
           [:label.form-label.fw-semibold {:for (name id)} label
            (when required? [:span.text-danger.ms-1 "*"])]
           (when (and filename (not (map? filename)) (seq filename))
             (if is-image?
               [:div.mb-2
                [:img {:src (str (:path crud/config) filename "?" (random-uuid))
                       :alt filename
                       :style "width: 100%; max-width: 100%; height: auto; border: 1px solid #dee2e6; border-radius: 4px; padding: 4px; cursor: pointer;"
                       :onclick "window.open(this.src, '_blank')"}]
                [:div.text-muted.small.mt-1 filename]]
               [:div.mb-2
                [:a {:href (str (:path crud/config) filename "?" (random-uuid))
                     :target "_blank"
                     :class "btn btn-outline-primary btn-sm"}
                 [:i.bi {:class (case (second (re-find #"\.(\w+)$" (str filename)))
                                  "pdf" "bi-file-earmark-pdf"
                                  "doc" "bi-file-earmark-word"
                                  "docx" "bi-file-earmark-word"
                                  "txt" "bi-file-earmark-text"
                                  "odt" "bi-file-earmark-text"
                                  "bi-file-earmark")}]
                 " " filename]]))
           [:input {:type "file"
                    :class "form-control form-control-lg"
                    :id (name id)
                    :name (name id)
                    :required (and required?
                                   (or (nil? field-value)
                                       (and (string? field-value) (empty? field-value))
                                       (and (map? field-value) (not (:tempfile field-value)))))
                    :accept accept-str}]])
        :computed
        ;; computed fields are displayed but not editable
        [:div.mb-3
         [:label.form-label.fw-semibold label]
         [:p.form-control-plaintext field-value]]

        ;; Default
        (form/build-field {:label label
                           :type "text"
                           :id (name id)
                           :name (name id)
                           :required required?
                           :value field-value}))
      field-error))))

(defn render-form
  "Renders a form for an entity based on its configuration.
   Optional subgrid-fk: FK field id to hide and render as hidden input instead.
   Optional return-url: URL to redirect to after saving (used for subgrid forms).
   Optional active-tab: tab pane id to reactivate after return.
   Optional edited-id: record id to scroll to on the parent grid after save.
   Optional errors: map (field-id keyword => message string) rendered inline on the form."
  ([entity row] (render-form entity row nil nil nil nil nil))
  ([entity row subgrid-fk] (render-form entity row subgrid-fk nil nil nil nil))
  ([entity row subgrid-fk return-url] (render-form entity row subgrid-fk return-url nil nil nil))
  ([entity row subgrid-fk return-url active-tab] (render-form entity row subgrid-fk return-url active-tab nil nil))
  ([entity row subgrid-fk return-url active-tab edited-id] (render-form entity row subgrid-fk return-url active-tab edited-id nil))
  ([entity row subgrid-fk return-url active-tab edited-id errors]
   (let [config (config/get-entity-config entity)
         fields (config/get-form-fields entity subgrid-fk)
         entity-name (name entity)
         href (str "/admin/" entity-name "/save")
         custom-form-fn (get-in config [:ui :form-fn])
         form-title (str (if (:id row) (i18n/tr :common/edit) (i18n/tr :common/new))
                         " " (resolve-title (:title config)))]
     (if custom-form-fn
       (custom-form-fn entity row)
       (let [fk-hidden (when (and subgrid-fk (get row subgrid-fk))
                         (form/build-field {:type "hidden"
                                            :id (name subgrid-fk)
                                            :name (name subgrid-fk)
                                            :value (get row subgrid-fk)}))
             return-url-hidden (when return-url
                                 (form/build-field {:type "hidden"
                                                    :id "return_url"
                                                    :name "return_url"
                                                    :value return-url}))
             active-tab-hidden (when active-tab
                                 (form/build-field {:type "hidden"
                                                    :id "active_tab"
                                                    :name "active_tab"
                                                    :value active-tab}))
             edited-id-hidden (when edited-id
                                (form/build-field {:type "hidden"
                                                   :id "edited_id"
                                                   :name "edited_id"
                                                   :value edited-id}))
             row (if (seq row)
                   (config/compute-missing-virtual-fields (:fields config) row)
                   row)
             field-elements (map #(render-field % row errors) fields)
             all-elements (cond-> field-elements
                            fk-hidden (as-> els (cons fk-hidden els))
                            return-url-hidden (as-> els (concat els [return-url-hidden]))
                            active-tab-hidden (as-> els (concat els [active-tab-hidden]))
                            edited-id-hidden (as-> els (concat els [edited-id-hidden])))
             cancel-base (or return-url
                             (if-let [id (:id row)]
                               (str "/admin/" entity-name "/" id)
                               (str "/admin/" entity-name)))
             cancel-q (str/join "&"
                                (filter seq [(when active-tab (str "active_tab=" active-tab))]))
             cancel-fragment (when edited-id
                               (str "#sg-row-" (when (seq active-tab) (str active-tab "-")) edited-id))
             cancel-url (cond
                          (and (seq cancel-q) cancel-fragment)
                          (str cancel-base "?" cancel-q cancel-fragment)
                          (seq cancel-q)
                          (str cancel-base "?" cancel-q)
                          cancel-fragment
                          (str cancel-base cancel-fragment)
                          :else
                          cancel-base)
             buttons (form/build-form-buttons {:cancel-url cancel-url})]
         (form/form href all-elements buttons form-title))))))

(defn- build-fields-map
  "Builds a field map for grid rendering from entity config."
  [entity]
  (let [display-fields (config/get-display-fields entity)]
    (apply array-map
           (mapcat (fn [field]
                     [(:id field) (resolve-label (:label field))])
                   display-fields))))

(defn render-grid
  "Renders a grid for an entity.
   If page-info is provided, renders server-paginated grid with sort/search."
  ([request entity rows]
   (render-grid request entity rows nil nil))
  ([request entity rows page-info current-params]
   (let [config (config/get-entity-config entity)
         entity-name (name entity)
         title (resolve-title (:title config))
         table-id (str entity-name "_table")
         fields (build-fields-map entity)
         href (str "/admin/" entity-name)
         actions (or (:actions config) config/default-actions)
         custom-grid-fn (get-in config [:ui :grid-fn])]
     (if custom-grid-fn
       (custom-grid-fn entity rows)
       (grid/build-grid request title rows table-id fields href actions page-info current-params)))))

(defn render-dashboard
  "Renders a read-only dashboard for an entity."
  [request title entity rows]
  (let [config (config/get-entity-config entity)
        entity-name (name entity)
        table-id (str entity-name "_dashboard")
        fields (build-fields-map entity)
        title (resolve-title title)
        custom-dashboard-fn (get-in config [:ui :dashboard-fn])]
    (if custom-dashboard-fn
      (custom-dashboard-fn entity rows)
      (grid/build-dashboard request title rows table-id fields))))

(defn render-report
  "Renders a report view with export buttons."
  [request title entity rows]
  (let [entity-name (name entity)
        table-id (str entity-name "_report")
        fields (build-fields-map entity)
        title (resolve-title title)]
    (grid/build-report request title rows table-id fields)))

(defn render-subgrid
  "Renders a subgrid for a parent-child relationship."
  [request entity parent-id rows]
  (let [config (config/get-entity-config entity)
        entity-name (name entity)
        title (resolve-title (:title config))
        table-id (str entity-name "_subgrid")
        fields (build-fields-map entity)
        href (str "/admin/" entity-name)
        actions (or (:actions config) config/default-actions)
        new-href (str href "/add-form/" parent-id)]
    (grid/build-grid-with-custom-new request title rows table-id fields href actions new-href)))

(defn render-error
  "Renders an error message."
  [message]
  [:div.alert.alert-danger.m-3
   [:i.bi.bi-exclamation-triangle.me-2]
   message])

(defn render-success
  "Renders a success message."
  [message]
  [:div.alert.alert-success.m-3
   [:i.bi.bi-check-circle.me-2]
   message])

(defn render-not-authorized
  "Renders a not authorized message."
  [entity _user-level]
  (let [config (config/get-entity-config entity)
        title (resolve-title (:title config))]
    (render-error
     (str (i18n/tr :error/unauthorized) ": "
          title))))
