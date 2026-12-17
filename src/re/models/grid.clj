(ns re.models.grid
  (:require
   [clojure.string :as st]
   [re.i18n.core :as i18n]
   [re.models.export :as export]
   [re.web.csrf :refer [csrf-field]]))

;; =============================================================================
;; Pagination rendering
;; =============================================================================

(defn- page-url [base-url params extra-params]
  (str base-url "?" (st/join "&"
                             (map (fn [[k v]]
                                    (str (name k) "=" (java.net.URLEncoder/encode (str v) "UTF-8")))
                                  (merge params extra-params)))))

(defn- pagination-link [label url active? disabled?]
  [:li.page-item
   {:class (str (when active? " active") (when disabled? " disabled"))}
   (if (or active? disabled?)
     [:a.page-link {:href "#" :tabindex "-1" :aria-disabled "true"} label]
     [:a.page-link {:href url} label])])

(defn pagination-bar
  "Renders a Bootstrap 5 pagination nav.
   page-info is a map with :page, :total-pages, :per-page, :total.
   base-url is the URL path to link to.
   current-params is a map of query params to preserve (search, sort-by, etc)."
  [page-info base-url current-params]
  (let [{:keys [page total-pages per-page total]} page-info]
    (when (and per-page (pos? per-page) total-pages (pos? total-pages))
      (let [base (dissoc current-params :page)]
        [:nav {:aria-label "Table pagination"}
         [:ul.pagination.pagination-sm.justify-content-center.mb-0.flex-wrap
          (pagination-link "&laquo;" (page-url base-url base {:page 1})
                           false (= page 1))
          (pagination-link "&lsaquo;" (page-url base-url base {:page (dec page)})
                           false (= page 1))
          (for [p (take 7
                        (if (<= total-pages 7)
                          (range 1 (inc total-pages))
                          (let [start (max 1 (- page 3))
                                end (min total-pages (+ page 3))]
                            (if (<= (- end start) 6)
                              (range start (inc end))
                              (sort (set (concat (range (max 1 (- page 3)) (inc page))
                                                 (range page (min (inc total-pages) (+ page 4))))))))))]
            (pagination-link (str p) (page-url base-url base {:page p})
                             (= p page) false))
          (when (> total-pages 7)
            (pagination-link "&hellip;" "#" false true))
          (pagination-link "&rsaquo;" (page-url base-url base {:page (inc page)})
                           false (= page total-pages))
          (pagination-link "&raquo;" (page-url base-url base {:page total-pages})
                           false (= page total-pages))]
         [:div.text-center.text-muted.small.mt-1
          (i18n/tr :grid/page-of {:page page :total-pages total-pages :total total})]]))))

;; =============================================================================
;; Sortable column header
;; =============================================================================

(defn sortable-header
  "Renders a sortable column header <th> with link.
   field-id is a keyword, field-label is a string.
   current-sort-by and current-sort-order control the active sort indicator.
   base-url is the URL path. current-params preserves existing params."
  [field-id field-label base-url current-params current-sort-by current-sort-order]
  (let [field-name (name field-id)
        is-active (= (name current-sort-by) field-name)
        new-order (if (and is-active (= current-sort-order :asc)) :desc :asc)
        sort-icon (cond
                    (not is-active) nil
                    (= current-sort-order :asc) [:i.bi.bi-arrow-up.ms-1]
                    :else [:i.bi.bi-arrow-down.ms-1])
        params (assoc current-params :sort-by field-name :sort-order (name new-order) :page 1)
        href (str base-url "?" (st/join "&"
                                        (map (fn [[k v]]
                                               (str (name k) "=" (java.net.URLEncoder/encode (str v) "UTF-8")))
                                             params)))]
    [:th.text-nowrap.text-uppercase.fw-semibold.px-2
     {:aria-sort (when is-active
                   (if (= current-sort-order :asc) "ascending" "descending"))}
     [:a {:href href
          :style "color:inherit;text-decoration:none;"}
      (st/upper-case field-label) sort-icon]]))

;; =============================================================================
;; Search form
;; =============================================================================

(defn search-form
  "Renders a search input above the table."
  [request base-url current-params]
  (let [search (get current-params :search "")
        params (dissoc current-params :search :page)]
    [:form {:method "GET" :action base-url :class "row gx-2 gy-1 align-items-center mb-3"}
     (doall
      (for [[k v] params]
        [:input {:type "hidden" :name (name k) :value (str v)}]))
     [:div.col-auto
      [:div.input-group.input-group-sm
       [:input.form-control
        {:type "search" :name "search" :placeholder (i18n/tr :common/search)
         :value search
         :aria-label (i18n/tr :common/search)}]
       [:button.btn.btn-outline-primary {:type "submit"}
        [:i.bi.bi-search]]]]
     (when (and search (not (st/blank? search)))
       [:div.col-auto
        [:a.btn.btn-sm.btn-outline-danger {:href base-url}
         [:i.bi.bi-x-lg] (i18n/tr :common/clear)]])]))

;; =============================================================================
;; Table head (with optional sortable headers)
;; =============================================================================

(defn build-grid-head
  "Renders a table header row with sortable columns and a New-record action cell.
   When page-info is provided, columns are rendered as sortable links."
  [request href fields & [args page-info current-params]]
  (let [new-record (:new args)
        {:keys [sort-by sort-order]} page-info]
    [:thead.table-light
     [:tr
      (for [field fields]
        (if (and page-info sort-by)
          (sortable-header (key field) (val field) href
                           (or current-params {})
                           (keyword (or sort-by :id)) (keyword (or sort-order :desc)))
          [:th.text-nowrap.text-uppercase.fw-semibold.px-2
           (st/upper-case (val field))]))
      [:th.text-center.px-2
       {:style "width:1%; white-space:nowrap; padding-left:0.25rem; padding-right:0.25rem;"}
       (when new-record
         [:a.btn.btn-success.btn-sm.fw-bold
          {:href (str href "/add-form") :role "button"}
          [:i.bi.bi-plus-lg.me-1]
          (i18n/tr :common/new)])]]]))

;; =============================================================================
;; Table body
;; =============================================================================

(defn build-grid-body
  "Renders table body rows with edit/delete action buttons.
   rows is a seq of record maps."
  [request rows href fields & [args]]
  (let [{:keys [edit delete]} args]
    [:tbody
      (if (empty? rows)
        [:tr
         [:td.text-center.text-muted.py-5
          {:colspan (+ (count fields) 1)}
          [:div.grid-empty-state
           [:i.bi.bi-inbox]
           [:p (i18n/tr :grid/no-records)]]]]
        (for [row rows]
          [:tr
           (for [field fields]
             [:td.text-break.align-middle
              {:data-label (val field)}
              ((key field) row)])
            [:td.text-center.align-middle
             {:data-label (i18n/tr :common/actions)
              :style "width:1%; white-space:nowrap; padding-left:0.25rem; padding-right:0.25rem;"}
            [:div.d-flex.justify-content-center.align-items-center.gap-1
             (when edit
               [:a.btn.btn-outline-primary.btn-sm.fw-semibold
                {:href (str href "/edit-form/" (:id row)) :role "button"}
                [:i.bi.bi-pencil.me-1]
                (i18n/tr :common/edit)])
             (when delete
               [:form {:method "POST"
                       :action (str href "/delete/" (:id row))
                       :style "display:inline"
                       :onsubmit (str "return confirm('" (i18n/tr :confirm/delete) "')")}
                (csrf-field)
                [:button.btn.btn-outline-danger.btn-sm.fw-semibold
                 {:type "submit"}
                 [:i.bi.bi-trash.me-1]
                 (i18n/tr :common/delete)]])]]]))]))

;; =============================================================================
;; Full grid (card + table + pagination + search)
;; =============================================================================

(defn- render-record-card
  "Renders a single record as a card."
  [row fields href actions]
  (let [{:keys [edit delete]} actions
        primary-field (first fields)
        primary-value (when primary-field ((key primary-field) row))]
    [:div.card.h-100.grid-record-card
     [:div.card-body
      [:div.d-flex.justify-content-between.align-items-start.mb-2
       [:h6.card-title.fw-bold.mb-0 (or primary-value (str "#" (:id row)))]
       [:span.badge.bg-secondary.rounded-pill (str "#" (:id row))]]
      (for [field (rest fields)]
        [:div.mt-2
         [:small.text-muted.fw-semibold (val field)]
         [:div.text-truncate ((key field) row)]])
      [:div.d-flex.gap-2.mt-3.pt-2.border-top
       (when edit
         [:a.btn.btn-sm.btn-outline-primary.fw-semibold
          {:href (str href "/edit-form/" (:id row)) :role "button"}
          [:i.bi.bi-pencil.me-1]
          (i18n/tr :common/edit)])
       (when delete
         [:form {:method "POST"
                 :action (str href "/delete/" (:id row))
                 :style "display:inline"
                 :onsubmit (str "return confirm('" (i18n/tr :confirm/delete) "')")}
          (csrf-field)
          [:button.btn.btn-sm.btn-outline-danger.fw-semibold
           {:type "submit"}
           [:i.bi.bi-trash.me-1]
           (i18n/tr :common/delete)]])]]]))

(defn build-grid-cards
  "Renders records as a responsive card grid instead of a table."
  [request title rows fields href actions]
  [:div.card.shadow-sm.mb-4
   [:div.card-header.bg-primary.text-white.py-3
    [:div.d-flex.align-items-center
     [:h5.mb-0.fw-bold title]
     [:span.grid-record-count (str (count rows))]]]
   [:div.card-body.p-3
    (search-form request href {})
    (if (empty? rows)
      [:div.grid-empty-state
       [:i.bi.bi-inbox]
       [:p (i18n/tr :grid/no-records)]]
      [:div.row.g-3
       (for [row rows]
         [:div.col-sm-6.col-lg-4.col-xl-3
          (render-record-card row fields href actions)])])]])

(defn build-grid
  "Renders a complete grid with search, sortable table, and pagination.
   Uses card view for small datasets (≤12 records) and table view for larger ones.
   Args:
   - request: Ring request
   - title: String heading
   - rows: Collection of record maps
   - table-id: String DOM id
   - fields: Array-map of {keyword label}
   - href: String base URL path
   - args: Map with :new, :edit, :delete booleans
   - page-info: Optional map with :page, :per-page, :total, :total-pages, :sort-by, :sort-order
   - current-params: Optional map of current query params (search, sort, etc.)"
  [request title rows table-id fields href & [args page-info current-params]]
  (let [args (or args {})
        total (or (:total page-info) (count rows))]
    ;; Use card view for small datasets without pagination
    (if (and (<= total 12) (not page-info))
      [:div.card.shadow-sm.mb-4
       [:div.card-header.bg-primary.text-white.py-3
        [:div.d-flex.align-items-center
         [:h5.mb-0.fw-bold title]
         [:span.grid-record-count (str total)]]]
       [:div.card-body.p-3
        (search-form request href (or current-params {}))
        (if (empty? rows)
          [:div.grid-empty-state
           [:i.bi.bi-inbox]
           [:p (i18n/tr :grid/no-records)]]
          [:div.row.g-3
           (for [row rows]
             [:div.col-sm-6.col-lg-4.col-xl-3
              (render-record-card row fields href args)])])]]
      ;; Use table view for larger datasets or when paginated
      [:div.card.shadow-sm.mb-4
       [:div.card-header.bg-primary.text-white.py-3
        [:div.d-flex.align-items-center
         [:h5.mb-0.fw-bold title]
         [:span.grid-record-count (str total)]]]
       [:div.card-body.p-3
        (search-form request href (or current-params {}))
        [:div.table-responsive
         [:table.table.table-hover.table-sm.align-middle.w-100.mb-0
          {:id table-id}
          (build-grid-head request href fields args page-info current-params)
          (build-grid-body request rows href fields args)]]
        (when page-info
          (pagination-bar page-info href (or current-params {})))]])))

;; =============================================================================
;; Dashboard (read-only table, no actions)
;; =============================================================================

(defn build-dashboard
  "Renders a read-only dashboard table."
  [request title rows table-id fields]
  [:div.card.shadow-sm.mb-4
   [:div.card-header.bg-primary.text-white.py-3
    [:h5.mb-0.fw-bold title]]
   [:div.card-body.p-3
    [:div.table-responsive
     [:table.table.table-hover.table-sm.align-middle.w-100.mb-0
      {:id table-id}
      [:thead.table-light
       [:tr
        (for [field fields]
          [:th.text-nowrap.text-uppercase.fw-semibold.px-2
           (st/upper-case (val field))])]]
      [:tbody
       (if (empty? rows)
         [:tr
          [:td.text-center.text-muted.py-5
           {:colspan (count fields)}
           [:div.grid-empty-state
            [:i.bi.bi-inbox]
            [:p (i18n/tr :grid/no-records)]]]]
          (for [row rows]
            [:tr
             (for [field fields]
               [:td.text-truncate.align-middle
                {:data-label (val field)}
                ((key field) row)])]))]]]]])

;; =============================================================================
;; Report (read-only table with export buttons)
;; =============================================================================

(defn- build-query-string
  "Builds a URL query string from a map of params, URL-encoding values."
  [params]
  (when (seq params)
    (st/join "&"
             (map (fn [[k v]]
                    (str (name k) "=" (java.net.URLEncoder/encode (str v) "UTF-8")))
                  params))))

(defn- filter-rows
  "Filters rows where any field value contains search string (case-insensitive)."
  [rows fields search]
  (let [s (st/lower-case search)]
    (filter (fn [row]
              (some (fn [[k _]]
                      (let [v (str (get row k ""))]
                        (st/includes? (st/lower-case v) s)))
                    fields))
            rows)))

(defn- sort-rows
  "Sorts rows by field-key, case-insensitive, in the given direction."
  [rows field-key direction]
  (let [key-fn #(st/lower-case (str (get % field-key "")))]
    (if (= direction :desc)
      (reverse (sort-by key-fn (remove nil? rows)))
      (sort-by key-fn (remove nil? rows)))))

(defn build-report
  "Renders a read-only report table with export buttons, search, and sort.
   Automatically handles ?export=csv, ?export=pdf, ?search=, ?sort-by=, and
   ?sort-order= query parameters from the request.
   Optional page-info and current-params can override auto-detection."
  [request title rows table-id fields & [page-info current-params]]
  (let [cp (or current-params
               (let [qp (:query-params request)]
                 (reduce-kv (fn [m k v]
                              (if (contains? #{"search" "sort-by" "sort-order"} k)
                                (assoc m (keyword k) v)
                                m))
                            {} (or qp {}))))
        search (get cp :search)
        rows (if (and search (not (st/blank? (str search))))
               (filter-rows rows fields search)
               rows)
        sort-by-field (get cp :sort-by)
        sort-order (get cp :sort-order "asc")
        rows (if sort-by-field
               (sort-rows rows (keyword sort-by-field) (keyword sort-order))
               rows)
        pi (or page-info
               (cond-> {}
                 sort-by-field (assoc :sort-by sort-by-field :sort-order sort-order)))
        export-fmt (get-in request [:query-params "export"])]
    (case export-fmt
      "csv"
      (let [csv-str (export/rows->csv rows fields)]
        {:type :response
         :response {:status 200
                    :headers {"Content-Type" "text/csv; charset=utf-8"
                              "Content-Disposition" (str "attachment; filename=\"" table-id ".csv\"")}
                    :body csv-str}})
      "pdf"
      (let [pdf-bytes (export/rows->pdf title rows fields)]
        {:type :response
         :response {:status 200
                    :headers {"Content-Type" "application/pdf"
                              "Content-Disposition" (str "attachment; filename=\"" table-id ".pdf\"")}
                    :body pdf-bytes}})
      ;; Default: render HTML with search and sort
      (let [base-url (:uri request)
            qs (build-query-string (dissoc cp :export))
            export-base (str base-url (when qs (str "?" qs)))]
        {:type :html
         :content
         [:div.card.shadow-sm.mb-4
          [:style "@media print{nav.navbar,footer,#export-toolbar,.search-form{display:none!important}body{overflow:visible!important}.container-fluid.pt-3{overflow:visible!important}.card{box-shadow:none!important;border:1px solid #dee2e6}.card-header.bg-primary{background:#0d6efd!important;color:#fff!important;-webkit-print-color-adjust:exact;print-color-adjust:exact}.table-responsive{overflow:visible!important}.report-content{max-height:none!important;overflow:visible!important}}"]
          [:div.card-header.bg-primary.text-white.py-3.d-flex.justify-content-between.align-items-center
           [:h5.mb-0.fw-bold title]
           [:div#export-toolbar.d-flex.gap-1
            [:a.btn.btn-sm.btn-light {:href (str export-base (if qs "&" "?") "export=csv") :role "button"}
             [:i.bi.bi-file-earmark-spreadsheet.me-1] (i18n/tr :common/export)]
            [:a.btn.btn-sm.btn-light {:href (str export-base (if qs "&" "?") "export=pdf") :role "button"}
             [:i.bi.bi-file-earmark-pdf.me-1] "PDF"]
            [:button.btn.btn-sm.btn-light {:type "button" :onclick "window.print()"}
             [:i.bi.bi-printer.me-1] (i18n/tr :common/print)]]]
          [:div.card-body.p-3
           [:div.search-form (search-form request base-url cp)]
           [:div.table-responsive
            [:table.table.table-hover.table-sm.align-middle.w-100.mb-0
             {:id table-id}
             [:thead.table-light
              [:tr
               (for [field fields]
                 (sortable-header (key field) (val field) base-url cp
                                  (keyword (or (:sort-by pi) "id"))
                                  (keyword (or (:sort-order pi) "asc"))))]]
             [:tbody
              (if (empty? rows)
                [:tr
                 [:td.text-center.text-muted.py-5
                  {:colspan (count fields)}
                  [:div.grid-empty-state
                   [:i.bi.bi-inbox]
                   [:p (i18n/tr :grid/no-records)]]]]
                (for [row rows]
                  [:tr
                   (for [field fields]
                     (let [cell-fn (get-in pi [:cell-fn (key field)])]
                       [:td.text-break.align-middle
                        {:data-label (val field)}
                        (if cell-fn (cell-fn row) ((key field) row))]))]))]]]]]}))))

;; =============================================================================
;; Grid with custom new-record URL (used by render-subgrid in tabgrid)
;; =============================================================================

(defn build-grid-with-custom-new
  "Builds a grid with a custom new-record URL.
   Used by render-subgrid for subgrid forms.
   Uses card view for small datasets (≤12 records) and table view for larger ones."
  [request title rows table-id fields href args custom-new-url]
  (let [new? (:new args)
        total (count rows)
        actions (assoc args :new false)]
    ;; Use card view for small datasets
    (if (<= total 12)
      [:div.card.shadow-sm.mb-4
       [:div.card-header.bg-primary.text-white.py-3
        [:div.d-flex.align-items-center
         [:h5.mb-0.fw-bold title]
         [:span.grid-record-count (str total)]
         (when new?
           [:a.btn.btn-success.btn-sm.fw-bold.ms-auto
            {:href custom-new-url :role "button"}
            [:i.bi.bi-plus-lg.me-1]
            (i18n/tr :common/new)])]]
       [:div.card-body.p-3
        (if (empty? rows)
          [:div.grid-empty-state
           [:i.bi.bi-inbox]
           [:p (i18n/tr :grid/no-records)]]
          [:div.row.g-3
           (for [row rows]
             [:div.col-sm-6.col-lg-4.col-xl-3
              (render-record-card row fields href actions)])])]]
      ;; Use table view for larger datasets
      [:div.card.shadow-sm.mb-4
       [:div.card-header.bg-primary.text-white.py-3
        [:div.d-flex.align-items-center
         [:h5.mb-0.fw-bold title]
         [:span.grid-record-count (str total)]]]
       [:div.card-body.p-3
        [:div.table-responsive
         [:table.table.table-hover.table-sm.align-middle.w-100.mb-0
          {:id table-id}
          [:thead.table-light
           [:tr
            (for [field fields]
              [:th.text-nowrap.text-uppercase.fw-semibold.px-2
               (st/upper-case (val field))])
            [:th.text-center.px-2
             {:style "width:1%; white-space:nowrap; padding-left:0.25rem; padding-right:0.25rem;"}
             [:div.d-flex.justify-content-center.align-items-center
              (when new?
                [:a.btn.btn-success.btn-sm.fw-bold
                 {:href custom-new-url :role "button"}
                 [:i.bi.bi-plus-lg.me-1]
                 (i18n/tr :common/new)])]]]]
         (build-grid-body request rows href fields args)]]]])))

(comment
  ;; Usage examples for pagination-bar
  (pagination-bar {:page 1 :total-pages 5 :per-page 10 :total 42}
                  "/admin/users" {:search "john" :sort-by "name" :sort-order "asc"})
  ;; Usage examples for build-grid
  (build-grid nil "Users"
              [{:id 1 :name "Alice"} {:id 2 :name "Bob"}]
              "users-table"
              (array-map :id "Id" :name "Name")
              "/admin/users"
              {:new true :edit true :delete true}
              {:page 1 :per-page 10 :total 2 :total-pages 1 :sort-by "name" :sort-order "asc"}
              {:search ""}))
