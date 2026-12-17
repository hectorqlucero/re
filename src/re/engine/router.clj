(ns re.engine.router
  (:require
   [clojure.string :as str]
   [compojure.core :refer [defroutes GET POST context]]
   [ring.util.response :refer [redirect]]
   [hiccup2.core :refer [html]]
   [re.engine.config :as config]
   [re.engine.query :as query]
   [re.engine.crud :as crud]
   [re.engine.render :as render]
   [re.tabgrid.core :as tabgrid]
   [re.tabgrid.data :as tabgrid-data]
   [re.models.export :as export]
   [re.models.util :refer [get-session-id user-level]]
   [re.i18n.core :as i18n]
   [re.layout :refer [application error-404]]))

(defn- get-entity-from-request
  "Extracts and validates entity from request parameters."
  [request]
  (let [entity-str (or (get-in request [:params :entity])
                       (get-in request [:route-params :entity]))
        entity (when entity-str (keyword entity-str))]
    (if entity
      (try
        (config/get-entity-config entity)
        entity
        (catch Exception _
          nil))
      nil)))

(defn- check-permission
  "Checks if user has permission to access entity."
  [entity request]
  (let [user-lvl (user-level request)]
    (config/has-permission? entity user-lvl)))

(defn- unauthorized-response
  "Returns an unauthorized response."
  [entity request]
  (let [title "Access Denied"
        ok (get-session-id request)
        content (render/render-not-authorized entity (user-level request))]
    (application request title ok nil content)))

(defn- render-html
  [hiccup-body]
  (str (html hiccup-body)))

(defn handle-grid
  "Handles grid/list view for an entity."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [config (config/get-entity-config entity)
              title (:title config)
              ok (get-session-id request)
              parent-id (get-in request [:params :id])
              open-accordion (get-in request [:params :open_accordion])
              ;; Validate to prevent XSS — only safe ID characters allowed
              safe-accordion (when (and open-accordion
                                        (re-matches #"[a-zA-Z0-9_\-]+" open-accordion))
                               open-accordion)
              js (when safe-accordion
                   [:script
                    (str "document.addEventListener('DOMContentLoaded',function(){"
                         "setTimeout(function(){"
                         "var p=document.getElementById('" safe-accordion "');"
                         "if(p&&!p.classList.contains('show')){"
                         "bootstrap.Collapse.getOrCreateInstance(p,{toggle:false}).show();"
                         "}},150);});")])
              ;; Always use TabGrid for consistency
              content (tabgrid/render-tabgrid request entity parent-id)]
          (application request title ok js content))
        (catch Exception e
          (println "[ERROR] Grid handler failed:" (.getMessage e))
          (.printStackTrace e)
          (let [title "Error"
                ok (get-session-id request)
                content (render/render-error (.getMessage e))]
            (application request title ok nil content))))
      (unauthorized-response entity request))
    (error-404 "Entity not found" "/")))

(defn handle-dashboard
  "Handles dashboard view for an entity.
   Supports optional export via ?export=csv or ?export=pdf."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [config (config/get-entity-config entity)
              title (:title config)
              ok (get-session-id request)
              rows (query/list-with-hooks entity)
              export-fmt (get-in request [:query-params "export"])]
          (case export-fmt
            "csv"
            (let [fields (tabgrid-data/build-fields-map entity)
                  csv-str (export/rows->csv rows fields)
                  filename (str (name entity) ".csv")]
              {:status 200
               :headers {"Content-Type" "text/csv; charset=utf-8"
                         "Content-Disposition" (str "attachment; filename=\"" filename "\"")}
               :body csv-str})
            "pdf"
            (let [fields (tabgrid-data/build-fields-map entity)
                  pdf-bytes (export/rows->pdf title rows fields)
                  filename (str (name entity) ".pdf")]
              {:status 200
               :headers {"Content-Type" "application/pdf"
                         "Content-Disposition" (str "attachment; filename=\"" filename "\"")}
               :body pdf-bytes})
            ;; Default: render HTML dashboard
            (let [content (render/render-dashboard request title entity rows)]
              (application request title ok nil content))))
        (catch Exception e
          (println "[ERROR] Dashboard handler failed:" (.getMessage e))
          (.printStackTrace e)
          (let [title "Error"
                ok (get-session-id request)
                content (render/render-error (.getMessage e))]
            (application request title ok nil content))))
      (unauthorized-response entity request))
    (error-404 "Entity not found" "/")))

(defn handle-add-form
  "Handles add form display. Renders a full page with the form."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [cfg (config/get-entity-config entity)
              title (str "New " (:title cfg))
              ok (get-session-id request)
              parent-id (get-in request [:params :parent_id])
              parent-entity-str (get-in request [:params :parent_entity])
              subgrid-fk (when (and parent-id parent-entity-str)
                           (let [parent-entity (keyword parent-entity-str)
                                 parent-config (try (config/get-entity-config parent-entity)
                                                    (catch Exception _ nil))
                                 matching-sg (first (filter #(= (:entity %) entity)
                                                            (:subgrids parent-config)))]
                             (:foreign-key matching-sg)))
              active-tab (get-in request [:params :active_tab])
              row (when (and parent-id subgrid-fk)
                    {subgrid-fk parent-id})
              return-url (when parent-entity-str
                           (str "/admin/" parent-entity-str
                                (when parent-id (str "/" parent-id))))
              content (render/render-form entity row subgrid-fk return-url active-tab)]
          (application request title ok nil content))
        (catch Exception e
          (println "[ERROR] Add form handler failed:" (.getMessage e))
          (.printStackTrace e)
          (application request "Error" (get-session-id request) nil
                       (render/render-error (.getMessage e)))))
      (application request "Not Authorized" (get-session-id request) nil
                   (render/render-error "Not authorized")))
    (error-404 "Entity not found" "/")))

(defn handle-edit-form
  "Handles edit form display. Renders a full page with the form."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [id (get-in request [:params :id])
              return-url (get-in request [:params :return_url])
              active-tab (get-in request [:params :active_tab])
              edited-id (get-in request [:params :edited_id])
              row (query/get-with-hooks entity id)
              cfg (config/get-entity-config entity)
              title (str "Edit " (:title cfg))
              ok (get-session-id request)]
          (if row
            (application request title ok nil
                         (render/render-form entity row nil return-url active-tab edited-id))
            (application request "Record Not Found" ok nil
                         (render/render-error "Record not found"))))
        (catch Exception e
          (println "[ERROR] Edit form handler failed:" (.getMessage e))
          (.printStackTrace e)
          (application request "Error" (get-session-id request) nil
                       (render/render-error (.getMessage e)))))
      (application request "Not Authorized" (get-session-id request) nil
                   (render/render-error "Not authorized")))
    (error-404 "Entity not found" "/")))

(defn handle-save
  "Handles form save (create/update)."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [params (or (:params request) (:form-params request) (:multipart-params request))
              user-id (get-in request [:session :user_id])
              config (config/get-entity-config entity)

              ;; Save record (audit is handled automatically by the crud wrappers)
              result (crud/save-record entity params {:user-id user-id})]
          (if (:success result)
            (let [entity-name (name entity)
                  parse-id (fn [v]
                             (cond
                               (number? v) (long v)
                               (string? v) (let [s (str/trim v)]
                                             (when (re-matches #"\d+" s)
                                               (Long/parseLong s)))
                               :else nil))
                  ;; Backward/forward compatible id resolution:
                  ;; - old style: :success returns inserted id
                  ;; - newer style: :data may contain :id
                  ;; - updates: submitted form :id should remain selected
                  selected-id (or (parse-id (:success result))
                                  (parse-id (:id result))
                                  (parse-id (get-in result [:data :id]))
                                  (parse-id (get params :id))
                                  (parse-id (get params "id")))
                  return-url (or (get params :return_url) (get params "return_url"))
                  active-tab (or (get params :active_tab) (get params "active_tab"))
                  url (or (let [base (if (and return-url active-tab)
                                       (str return-url
                                            (if (.contains ^String return-url "?") "&" "?")
                                            "active_tab=" active-tab)
                                       return-url)]
                            (when base
                              (if selected-id
                                (str base "#sg-row-"
                                     (when (seq active-tab) (str active-tab "-"))
                                     selected-id)
                                base)))
                          (str "/admin/" entity-name
                               (when selected-id
                                 (str "/" selected-id))))]
              (redirect url))
            (let [entity-name (name entity)
                  pget (fn [k] (or (get params k) (get params (name k))))
                  return-url (pget :return_url)
                  active-tab (pget :active_tab)
                  edited-id (pget :edited_id)
                  submitted-row (into {}
                                      (map (fn [[k v]] [(keyword k) v]))
                                      params)
                  errors-map (into {}
                                  (map (fn [{:keys [field message]}]
                                         [field message]))
                                  (:errors result))
                  title (str (if (or (get params :id) (get params "id"))
                               (i18n/tr :common/edit)
                               (i18n/tr :common/new))
                             " " (:title config))
                  ok (get-session-id request)]
              (application request title ok nil
                           (render/render-form entity submitted-row nil return-url active-tab edited-id errors-map)))))
        (catch Exception e
          (println "[ERROR] Save handler failed:" (.getMessage e))
          (.printStackTrace e)
          {:status 500
           :headers {"Content-Type" "application/json"}
           :body (str "{\"ok\":false,\"error\":" (pr-str (.getMessage e)) "}")}))
      {:status 403
       :headers {"Content-Type" "application/json"}
       :body "{\"ok\":false,\"error\":\"Not authorized\"}"})
    {:status 404
     :headers {"Content-Type" "application/json"}
     :body "{\"ok\":false,\"error\":\"Entity not found\"}"}))

(defn handle-delete
  "Handles record deletion."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [id (get-in request [:params :id])
              return-url (get-in request [:params :return_url])
              active-tab (get-in request [:params :active_tab])
              config (config/get-entity-config entity)
              entity-name (name entity)

              ;; Delete record (audit is handled automatically by the crud wrappers)
              result (crud/delete-record entity id)]

          (if (:success result)
            (let [redirect-url (if (and return-url active-tab)
                                 (str return-url
                                      (if (.contains ^String return-url "?") "&" "?")
                                      "active_tab=" active-tab)
                                 (or return-url (str "/admin/" entity-name)))]
              {:status 302
               :headers {"Location" redirect-url}})
            (error-404 (or (:error result) "Unable to delete record!")
                       (str "/admin/" entity-name))))
        (catch Exception e
          (println "[ERROR] Delete handler failed:" (.getMessage e))
          (.printStackTrace e)
          (error-404 (.getMessage e) (str "/admin/" (name entity)))))
      (error-404 "Not authorized" "/"))
    (error-404 "Entity not found" "/")))

(defn handle-subgrid
  "Handles subgrid AJAX requests."
  [request]
  (if-let [entity (get-entity-from-request request)]
    (if (check-permission entity request)
      (try
        (let [parent-id (get-in request [:params :parent_id])
              parent-entity-str (get-in request [:params :parent_entity])
              config (config/get-entity-config entity)

              ;; Get all rows first
              all-rows (query/list-records entity)

              ;; Filter by parent FK if we have parent info
              ;; Try to find the FK field automatically
              rows (if parent-id
                     (let [parent-entity (when parent-entity-str (keyword parent-entity-str))
                           ;; Find FK field that references parent entity
                           fk-field (or
                                     ;; Look for FK in subgrid config
                                     (when parent-entity
                                       (let [parent-config (try (config/get-entity-config parent-entity) (catch Exception _ nil))
                                             subgrids (:subgrids parent-config)
                                             matching-sg (first (filter #(= (:entity %) entity) subgrids))]
                                         (:foreign-key matching-sg)))
                                     ;; Try common patterns: id_propiedades → :id_propiedad
                                     (let [fields (:fields config)
                                           fk-candidates (filter #(= :select (:type %)) fields)]
                                       (:id (first fk-candidates))))]
                       (if fk-field
                         (filter #(= (str (get % fk-field)) (str parent-id)) all-rows)
                         (do
                           (println "[WARN] Could not determine FK field for subgrid filtering")
                           all-rows)))
                     all-rows)

              content (render/render-subgrid request entity parent-id rows)]

          {:status 200
           :headers {"Content-Type" "text/html"}
           :body (render-html content)})
        (catch Exception e
          (println "[ERROR] Subgrid handler failed:" (.getMessage e))
          (.printStackTrace e)
          {:status 500
           :headers {"Content-Type" "text/html"}
           :body (render-html (render/render-error (.getMessage e)))}))
      {:status 403
       :headers {"Content-Type" "text/html"}
       :body (render-html (render/render-error "Not authorized"))})
    {:status 404
     :headers {"Content-Type" "text/html"}
     :body (render-html (render/render-error "Entity not found"))}))

(defroutes engine-routes
  ;; Admin Grid Routes
  (context "/admin/:entity" [entity]
    (GET "/" request
      (handle-grid (assoc-in request [:params :entity] entity)))

    (GET "/add-form" request
      (handle-add-form (assoc-in request [:params :entity] entity)))

    (GET "/add-form/:parent_id" [parent_id :as request]
      (handle-add-form (-> request
                           (assoc-in [:params :entity] entity)
                           (assoc-in [:params :parent_id] parent_id))))

    (GET "/edit-form/:id" [id :as request]
      (handle-edit-form (-> request
                            (assoc-in [:params :entity] entity)
                            (assoc-in [:params :id] id))))

    (POST "/save" request
      (handle-save (assoc-in request [:params :entity] entity)))

    ;; Modern delete path used by forms and AJAX
    (POST "/delete/:id" [id :as request]
      (handle-delete (-> request
                         (assoc-in [:params :entity] entity)
                         (assoc-in [:params :id] id))))

    ;; Backward-compatible GET delete path for legacy links or older framework behavior
    (GET "/delete/:id" [id :as request]
      (handle-delete (-> request
                         (assoc-in [:params :entity] entity)
                         (assoc-in [:params :id] id))))

    (GET "/subgrid" request
      (handle-subgrid (assoc-in request [:params :entity] entity)))

    ;; Record selection route: /admin/:entity/:id → grid with parent
    (GET "/:id" [id :as request]
      (handle-grid (-> request
                       (assoc-in [:params :entity] entity)
                       (assoc-in [:params :id] id)))))

  ;; Dashboard Routes
  (GET "/dashboard/:entity" [entity :as request]
    (handle-dashboard (assoc-in request [:params :entity] entity)))

  ;; Development/Admin Routes
  (GET "/admin/reload-config" _request
    (try
      (config/reload-all!)
      {:status 200
       :headers {"Content-Type" "text/html"}
       :body (str "<html><body style='font-family: monospace; padding: 20px;'>"
                  "<h2>Configuration Reloaded</h2>"
                  "<p>All entity configurations have been reloaded from disk.</p>"
                  "<ul>"
                  "<li>Entity EDN files: reloaded</li>"
                  "<li>Hook functions: reloaded</li>"
                  "<li>Config cache: cleared</li>"
                  "</ul>"
                  "<p><a href='javascript:history.back()'>← Go Back</a></p>"
                  "</body></html>")}
      (catch Exception e
        {:status 500
         :headers {"Content-Type" "text/html"}
         :body (str "<html><body style='font-family: monospace; padding: 20px;'>"
                    "<h2>Reload Failed</h2>"
                    "<pre>" (.getMessage e) "</pre>"
                    "<p><a href='javascript:history.back()'>← Go Back</a></p>"
                    "</body></html>")}))))

(defn get-routes
  "Returns the dynamic engine routes to be included in the main app."
  []
  engine-routes)

(comment
  ;; The engine routes replace all generated controller/model/view files
  ;; Simply include in your main routes:
  ;; (def app-routes
  ;;   (routes
  ;;     ... other routes ...
  ;;     (wrap-login (wrap-routes (engine/get-routes)))
  ;;     ...))
  )
