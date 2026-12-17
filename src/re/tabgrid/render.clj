(ns re.tabgrid.render
  "Responsive TabGrid rendering for generated CRUD pages."
  (:require
   [clojure.string :as str]
   [hiccup.util :refer [raw-string]]
   [ring.util.codec :as ring-codec]
   [re.engine.config :as config]
   [re.i18n.core :as i18n]
   [re.models.crud :as crud]
   [re.web.csrf :refer [csrf-field]]))

(declare action-btns-1toN one-to1-action-btns m2m-action-btns)

(defn get-record-id [entity-name row]
  (try
    (let [pk (:primary-key (config/get-entity-config entity-name))]
      (if (and pk (vector? pk) (> (count pk) 1))
        (str/join "|" (map #(get row %) pk))
        (:id row)))
    (catch Exception _ (:id row))))

(def ^:private image-exts #{"jpg" "jpeg" "png" "gif" "bmp" "webp" "svg"})

(defn- file-extension [filename]
  (when (and filename (string? filename))
    (let [parts (str/split filename #"\.")]
      (when (> (count parts) 1)
        (str/lower-case (last parts))))))

(defn- field-value [value]
  (cond
    (and (string? value) (re-find #"^<" value)) (raw-string value)
    (nil? value) [:span.text-muted "—"]
    (and (string? value)
         (seq value)
         (contains? image-exts (file-extension value)))
    (let [path (str (:path crud/config) value "?" (random-uuid))]
      [:img.rounded.shadow-sm.border
       {:src path :alt value
        :style "max-height: 52px; width: auto; object-fit: cover; cursor: pointer; transition: transform 0.15s ease, box-shadow 0.15s ease;"
        :onmouseover "this.style.transform='scale(1.15)';this.style.boxShadow='0 4px 12px rgba(0,0,0,0.2)'"
        :onmouseout "this.style.transform='scale(1)';this.style.boxShadow=''"
        :onclick "window.open(this.src, '_blank')"}])
    :else value))

(def ^:private badge-color-default "bg-primary-subtle text-primary-emphasis")

(def ^:private badge-color-by-value
  {"t" "bg-success-subtle text-success-emphasis"
   "true" "bg-success-subtle text-success-emphasis"
   "si" "bg-success-subtle text-success-emphasis"
   "sí" "bg-success-subtle text-success-emphasis"
   "activo" "bg-success-subtle text-success-emphasis"
   "disponible" "bg-success-subtle text-success-emphasis"
   "en biblioteca" "bg-success-subtle text-success-emphasis"
   "f" "bg-secondary-subtle text-secondary-emphasis"
   "false" "bg-secondary-subtle text-secondary-emphasis"
   "no" "bg-secondary-subtle text-secondary-emphasis"
   "inactivo" "bg-secondary-subtle text-secondary-emphasis"
   "extraviado" "bg-danger-subtle text-danger-emphasis"
   "no disponible" "bg-danger-subtle text-danger-emphasis"
   "cancelado" "bg-danger-subtle text-danger-emphasis"
   "prestado" "bg-warning-subtle text-warning-emphasis"
   "pendiente" "bg-warning-subtle text-warning-emphasis"
   "en proceso" "bg-warning-subtle text-warning-emphasis"})

(defn- option-value-label
  "Resolves the display label of an option value (e.g. radio/select choices)."
  [field value]
  (some (fn [opt]
          (when (= (str (:value opt)) (str value))
            (:label opt)))
        (:options field)))

(defn- option-badge
  [value label]
  (let [color (get badge-color-by-value
                   (str/lower-case (str value))
                   badge-color-default)]
    [:span.badge.rounded-pill.fw-semibold.fs-7.px-2 {:class color} label]))

(defn- display-value
  "Renders a cell/summary value using its field config: option values (radio/select)
   become labeled badges, everything else falls through to field-value."
  [field value]
  (if (and field (seq (:options field)) (some? value))
    (if-let [label (option-value-label field value)]
      (option-badge value label)
      (field-value value))
    (field-value value)))

(defn- field-config-map
  "Maps field-id -> field config for an entity (best-effort)."
  [entity-name]
  (try
    (into {} (map (fn [f] [(:id f) f]))
          (:fields (config/get-entity-config entity-name)))
    (catch Exception _ {})))

(def ^:private field-type-icon
  {:text "bi-type"
   :email "bi-envelope"
   :number "bi-123"
   :decimal "bi-currency-exchange"
   :date "bi-calendar"
   :datetime "bi-calendar-date"
   :radio "bi-ui-radios"
   :checkbox "bi-check-square"
   :select "bi-menu-button-wide"
   :textarea "bi-textarea-resize"
   :file "bi-file-earmark"
   :pdf "bi-file-earmark-pdf"
   :document "bi-file-earmark-word"
   :hidden "bi-eye-slash"
   :fk "bi-arrow-repeat"
   :imagen "bi-image"
   :image "bi-image"
   :phone "bi-telephone"
   :url "bi-link"
   :currency "bi-currency-dollar"
   :percentage "bi-percent"})

(def ^:private field-type-color
  {:text "text-body"
   :email "text-primary"
   :number "text-info"
   :decimal "text-info"
   :date "text-warning"
   :datetime "text-warning"
   :radio "text-secondary"
   :checkbox "text-success"
   :select "text-secondary"
   :textarea "text-secondary"
   :file "text-danger"
   :pdf "text-danger"
   :document "text-primary"
   :hidden "text-muted"
   :fk "text-secondary"
   :imagen "text-success"
   :image "text-success"
   :phone "text-success"
   :url "text-primary"
   :currency "text-warning"
   :percentage "text-info"})

(defn- row-label [fields row]
  (or (some (fn [[fid _]]
              (when (not= fid :id)
                (let [v (get row fid)]
                  (when (and (string? v) (seq v)) v))))
            fields)
      (str "#" (:id row))))

(defn- row-label-and-rest [fields row]
  (let [label-field (first (filter (fn [[fid _]]
                                     (and (not= fid :id)
                                          (let [v (get row fid)]
                                            (and (string? v) (seq v)))))
                                   fields))]
    [label-field (rest (drop-while #(not= label-field %) fields))]))

(defn- row-subtitle [fields row]
  (let [[_label remaining] (row-label-and-rest fields row)]
    (some (fn [[fid _]]
            (when (not= fid :id)
              (let [v (get row fid)]
                (when (and (string? v) (seq v)) v))))
          remaining)))

(defn- render-record-list [entity-name fields all-rows selected-id actions]
  (let [list-id   (str "record-list-" entity-name)
        search-id (str list-id "-search")
        count-id  (str list-id "-count")
        total     (count all-rows)
        new-url   (when (:new actions)
                    (str "/admin/" entity-name "/add-form"))]
    [:div.card.mb-4.shadow-sm.border-0.tg-list-card
     [:div.card-header.border-0.pb-0
      [:div.d-flex.justify-content-between.align-items-center.mb-3
       [:div.d-flex.align-items-center.gap-2
        [:h5.mb-0.fw-bold (i18n/tr :tabgrid/record-list)]
        [:span.badge.rounded-pill.bg-primary-subtle.text-primary-emphasis.fw-semibold
         {:id count-id} (str total)]]
       (when new-url
         [:a.btn.btn-primary.btn-sm.px-3.fw-semibold.shadow-sm.d-none.d-sm-inline-flex
          {:href new-url}
          [:i.bi.bi-plus-lg.me-1] (i18n/tr :common/new)])]
      ;; ── Search bar with Ctrl+K hint ──
      [:div.input-group.input-group-sm.tg-search-group
       [:span.input-group-text.bg-light.border-end-0
        [:i.bi.bi-search.text-muted]]
       [:input.form-control.bg-light.border-start-0
        {:type "text"
         :id search-id
         :placeholder (i18n/tr :common/search)
         :style "border-left: 0;"
         :oninput (str "var q=this.value.toLowerCase();"
                       "var items=document.getElementById('" list-id "').querySelectorAll('.list-group-item[data-id]');"
                       "var c=0;"
                       "for(var i=0;i<items.length;i++){"
                       "var show=items[i].textContent.toLowerCase().indexOf(q)!==-1;"
                       "items[i].style.display=show?'':'none';"
                       "if(show)c++;}"
                       "var ct=document.getElementById('" count-id "');"
                       "if(ct)ct.textContent=c;")}]
       ;; Ctrl+K hint (hidden on mobile)
       [:span.tg-kbd-hint.d-none.d-lg-inline-flex "Ctrl+K"]
       [:button.btn.btn-outline-secondary.border-start-0
        {:type "button"
         :onclick (str "this.previousElementSibling.previousElementSibling.value='';"
                       "this.previousElementSibling.previousElementSibling.dispatchEvent(new Event('input'));"
                       "this.previousElementSibling.previousElementSibling.focus()")}
        [:i.bi.bi-x-lg]]]]
     ;; ── Scroll wrapper ──
     [:div.tg-list-scroll
      {:id list-id}
      [:div.list-group.border-0
       (for [row all-rows
             :let [rid (str (get-record-id entity-name row))
                   active? (= rid selected-id)]
             :when row]
         [:a.list-group-item.list-group-item-action.py-2
          {:href (str "/admin/" entity-name "/" rid)
           :class (when active? "active")
           :data-id rid}
          [:div.d-flex.justify-content-between.align-items-center
           [:div.me-2.min-w-0
            [:div.fw-semibold.text-truncate.small {:title (row-label fields row)} (row-label fields row)]
            (when-let [subtitle (row-subtitle fields row)]
              [:div.text-muted.text-truncate.subtitle {:title subtitle} subtitle])]
           [:span.badge.rounded-pill.bg-secondary-subtle.text-secondary-emphasis.flex-shrink-0.ms-2.fs-7
            (str "#" rid)]]])
       (when (zero? total)
         [:div.text-center.py-5.tg-empty-state
          [:div.d-inline-flex.align-items-center.justify-content-center.rounded-3.bg-body-tertiary.mb-3
           {:style "width: 64px; height: 64px;"}
           [:i.bi.bi-inbox.fs-1.text-body-tertiary]]
          [:h6.fw-semibold.text-muted.mb-1 (i18n/tr :grid/no-records)]
          (when new-url
            [:a.btn.btn-sm.btn-outline-primary.px-3.fw-semibold.mt-2
             {:href new-url}
             [:i.bi.bi-plus-circle.me-1] (i18n/tr :common/new)])])]]
     ;; ── Mobile FAB: "New" button ──
     (when new-url
       [:a.tg-fab.d-sm-none
        {:href new-url :title (i18n/tr :common/new)}
        [:i.bi.bi-plus-lg]])]))

(defn- subgrid-pane-search-bar
  "Renders a persistent search input for a subgrid table. Keyed by sg-key."
  [sg-key]
  [:div.px-3.py-2.tg-sg-search-bar.d-flex.align-items-center.gap-2
   [:div.input-group.input-group-sm
    [:span.input-group-text.border-0.bg-body-tertiary.text-muted
     [:i.bi.bi-search {:style "font-size: 0.8rem;"}]]
    [:input.form-control.border-0.bg-body-tertiary.tg-sg-search
     {:type "text"
      :placeholder (i18n/tr :subgrid/search)
      :data-sg-key sg-key
      :aria-label (i18n/tr :subgrid/search)}]
    [:button.btn.btn-outline-secondary.border-0.tg-sg-clear
     {:type "button"
      :data-sg-key sg-key
      :title (i18n/tr :subgrid/clear-filter)
      :style "display:none;"}
     [:i.bi.bi-x-lg]]]
   [:small.text-muted.tg-sg-count {:data-sg-key sg-key :style "white-space:nowrap;"}]])

(defn subgrid-pane-body
  "Renders the body content for a subgrid: search bar + table with all records.
   Used by both accordion rendering and AJAX refresh (/tabgrid/subgrid-pane)."
  [entity-name parent-id subgrid & {:keys [show-all?]}]
  (let [sg-entity  (:entity subgrid)
        sg-name    (name sg-entity)
        sg-fields  (:fields subgrid)
        actions    (:actions subgrid)
        records    (:records subgrid)
        field-map  (field-config-map (if (= :many-to-many (:relationship-type subgrid))
                                       (:related-entity subgrid)
                                       sg-entity))
        sg-key     (str entity-name "-" sg-name)
        return-url (str "/admin/" entity-name "/" parent-id)]
    (list
     (when (seq records)
       (subgrid-pane-search-bar sg-key))
     (if (seq records)
       [:div.table-responsive
        [:table.table.table-hover.mb-0.tg-sg-table
         {:data-sg-key sg-key}
         [:thead.bg-body-tertiary
          [:tr
           (for [[fid label] sg-fields]
             [:th.fw-semibold.text-uppercase.fs-7.text-muted.px-3 label])
           [:th.text-center.fw-semibold.text-uppercase.fs-7.text-muted.px-3.tg-sg-actions (i18n/tr :common/actions)]]]
         [:tbody
          (for [record records
                :let [rid (:id record)]]
            ^{:key rid}
            [:tr {:id (str "sg-row-" sg-name "-" rid)}
             (for [[fid label] sg-fields]
               [:td.px-3.py-2 {:data-label label}
                (display-value (get field-map fid) (get record fid))])
             [:td.text-center.text-nowrap.px-3.py-2.tg-sg-actions {:data-label (i18n/tr :common/actions)}
              (case (:relationship-type subgrid)
                :many-to-many (m2m-action-btns subgrid parent-id record return-url)
                :one-to-one   (one-to1-action-btns sg-name actions return-url record)
                (action-btns-1toN sg-name actions return-url record))]])]]]
       [:div.text-center.py-5.tg-empty-state
        [:div.d-inline-flex.align-items-center.justify-content-center.rounded-3.bg-body-tertiary.mb-3
         {:style "width: 64px; height: 64px;"}
         [:i.bi.bi-inbox.fs-1.text-body-tertiary]]
        [:h6.fw-semibold.text-muted.mb-1 (i18n/tr :grid/no-records)]
        (when (:new actions)
          [:a.btn.btn-sm.btn-outline-primary.px-3.fw-semibold.mt-2
           {:href (str "/admin/" sg-name "/add-form/" parent-id
                       "?return_url=" (ring-codec/url-encode return-url)
                       "&parent_entity=" entity-name
                       "&active_tab=" sg-name)}
           [:i.bi.bi-plus-circle.me-1] (i18n/tr :common/new)])]))))

(defn- pivot-fields?
  [through-table parent-fk related-fk]
  (try
    (let [cfg     (config/get-entity-config through-table)
          fk-ids  #{parent-fk related-fk}
          visible (remove #(or (= :hidden (:type %))
                               (contains? fk-ids (:id %)))
                          (:fields cfg))]
      (seq visible))
    (catch Exception _ false)))

(defn- m2m-action-btns
  [subgrid parent-id record return-url]
  (let [through-table (:through-table subgrid)
        parent-fk     (name (:foreign-key subgrid))
        related-fk    (name (:related-fk subgrid))
        related-id    (:id record)
        sg-name       (name (:entity subgrid))]
    [:div.d-flex.gap-1
     (when (pivot-fields? through-table
                          (keyword parent-fk) (keyword related-fk))
       [:a.btn.btn-outline-secondary.btn-sm.rounded-pill
        {:href (str "/tabgrid/pivot-form"
                    "?through_table=" (name through-table)
                    "&parent_fk=" parent-fk
                    "&parent_id=" parent-id
                    "&related_fk=" related-fk
                    "&related_id=" related-id
                    "&return_url=" (ring-codec/url-encode return-url)
                    "&active_tab=" sg-name)
         :title (i18n/tr :common/edit)}
        [:i.bi.bi-sliders]])
     [:form.d-inline
      {:method "POST"
       :action "/tabgrid/dissociate"}
      (csrf-field)
      [:input {:type "hidden" :name "through_table" :value (name through-table)}]
      [:input {:type "hidden" :name "parent_fk" :value parent-fk}]
      [:input {:type "hidden" :name "parent_id" :value (str parent-id)}]
      [:input {:type "hidden" :name "related_fk" :value related-fk}]
      [:input {:type "hidden" :name "related_id" :value (str related-id)}]
      [:input {:type "hidden" :name "return_url" :value return-url}]
      [:input {:type "hidden" :name "active_tab" :value sg-name}]
      [:button.btn.btn-outline-danger.btn-sm.rounded-pill
       {:type "submit"
        :onclick "return confirm('¿Desvincular?')"
        :title (i18n/tr :subgrid/unlink)}
       [:i.bi.bi-x-lg]]]]))

(defn- one-to1-action-btns
  [sg-name actions return-url record]
  (when (:edit actions)
    [:a.btn.btn-outline-primary.btn-sm.rounded-pill
     {:href (str "/admin/" sg-name "/edit-form/" (:id record)
                 "?return_url=" (ring-codec/url-encode return-url)
                 "&edited_id=" (:id record)
                 "&active_tab=" sg-name)
      :title (i18n/tr :common/edit)}
     [:i.bi.bi-pencil.me-1] (i18n/tr :common/edit)]))

(defn- action-btns-1toN
  [sg-name actions return-url record]
  (let [rid (:id record)]
    [:div.d-flex.gap-1
     (when (:edit actions)
       [:a.btn.btn-outline-primary.btn-sm.rounded-pill
        {:href (str "/admin/" sg-name "/edit-form/" rid
                    "?return_url=" (ring-codec/url-encode return-url)
                    "&edited_id=" rid
                    "&active_tab=" sg-name)
         :title (i18n/tr :common/edit)}
        [:i.bi.bi-pencil.me-1] (i18n/tr :common/edit)])
     (when (:delete actions)
       [:form.d-inline
        {:method "POST"
         :action (str "/admin/" sg-name "/delete/" rid)}
        (csrf-field)
        [:input {:type "hidden" :name "return_url" :value return-url}]
        [:input {:type "hidden" :name "active_tab" :value sg-name}]
        [:button.btn.btn-outline-danger.btn-sm.rounded-pill
         {:type "submit" :onclick "return confirm('¿Está seguro?')"
          :title (i18n/tr :common/delete)}
         [:i.bi.bi-trash3.me-1] (i18n/tr :common/delete)]])]))

(defn- render-m2m-card
  [entity-name parent-id subgrid]
  (let [sg-entity  (:entity subgrid)
        sg-name    (name sg-entity)
        body-id    (str "sg-body-" entity-name "-" sg-name)
        return-url (str "/admin/" entity-name "/" parent-id)
        through     (name (:through-table subgrid))
        parent-fk   (name (:foreign-key subgrid))
        related-fk  (name (:related-fk subgrid))
        related-ent (name (:related-entity subgrid))
        new-url     (str "/tabgrid/link-form"
                         "?through_table=" through
                         "&parent_fk=" parent-fk
                         "&parent_id=" parent-id
                         "&related_entity=" related-ent
                         "&related_fk=" related-fk
                         "&return_url=" (ring-codec/url-encode return-url)
                         "&open_accordion=" body-id
                         "&active_tab=" sg-name)]
    [:div.accordion-item.tg-subgrid-m2m
     {:id (str "sg-card-" entity-name "-" related-ent)}
     [:div.accordion-header.d-flex.align-items-center
      [:button.accordion-button.collapsed.py-3
       {:type "button"
        :data-bs-toggle "collapse"
        :data-bs-target (str "#" body-id)
        :aria-expanded "false"
        :aria-controls body-id}
       [:div.d-flex.align-items-center.gap-2.flex-grow-1.min-w-0
        [:div.bg-primary-subtle.rounded-2.d-flex.align-items-center.justify-content-center.shadow-sm.flex-shrink-0
         {:style "width: 36px; height: 36px;"}
         [:i.bi.text-primary-emphasis.fs-6 {:class (:icon subgrid)}]]
        [:div.min-w-0
         [:div.d-flex.align-items-center.gap-2
          [:span.fw-semibold.text-truncate (:title subgrid)]
          [:span.badge.rounded-pill.bg-primary-subtle.text-primary-emphasis.fs-7.fw-semibold "M:M"]]
         [:small.text-muted (str (or (:count subgrid) 0) " " (i18n/tr :subgrid/linked))]]]]
      [:a.btn.btn-sm.btn-primary.px-3.fw-semibold.shadow-sm.flex-shrink-0.ms-2.me-3
       {:href new-url :onclick "event.stopPropagation()"}
       [:i.bi.bi-link-45deg.me-1] (i18n/tr :subgrid/link)]]
     [:div.accordion-collapse.collapse
      {:id body-id
       :data-bs-parent (str "#subgrids-" entity-name)}
      [:div.accordion-body.p-0
       (subgrid-pane-body entity-name parent-id subgrid)]]]))

(defn- render-1to1-card
  [entity-name parent-id subgrid]
  (let [sg-entity  (:entity subgrid)
        sg-name    (name sg-entity)
        body-id    (str "sg-body-" entity-name "-" sg-name)
        record     (:record subgrid)
        actions    (:actions subgrid)
        return-url (str "/admin/" entity-name "/" parent-id)
        new-url    (when (and (:new actions) (not record))
                     (str "/admin/" sg-name "/add-form/" parent-id
                          "?return_url=" (ring-codec/url-encode return-url)
                          "&parent_entity=" entity-name
                          "&active_tab=" sg-name))]
    [:div.accordion-item.tg-subgrid-1to1
     {:id (str "sg-card-" entity-name "-" sg-name)}
     [:div.accordion-header.d-flex.align-items-center
      [:button.accordion-button.collapsed.py-3
       {:type "button"
        :data-bs-toggle "collapse"
        :data-bs-target (str "#" body-id)
        :aria-expanded "false"
        :aria-controls body-id}
       [:div.d-flex.align-items-center.gap-2.flex-grow-1.min-w-0
        [:div.bg-info-subtle.rounded-2.d-flex.align-items-center.justify-content-center.shadow-sm.flex-shrink-0
         {:style "width: 36px; height: 36px;"}
         [:i.bi.text-info-emphasis.fs-6 {:class (:icon subgrid)}]]
        [:div.min-w-0
         [:div.d-flex.align-items-center.gap-2
          [:span.fw-semibold.text-truncate (:title subgrid)]
          [:span.badge.rounded-pill.bg-info-subtle.text-info-emphasis.fs-7.fw-semibold "1:1"]]
         [:small.text-muted (if record (i18n/tr :subgrid/has-record) (i18n/tr :subgrid/no-record))]]]]
      (when new-url
        [:a.btn.btn-sm.btn-info.px-3.fw-semibold.text-white.shadow-sm.flex-shrink-0.ms-2.me-3
         {:href new-url :onclick "event.stopPropagation()"}
         [:i.bi.bi-plus.me-1] (i18n/tr :common/new)])]
     [:div.accordion-collapse.collapse
      {:id body-id
       :data-bs-parent (str "#subgrids-" entity-name)}
      [:div.accordion-body.p-0
       (subgrid-pane-body entity-name parent-id subgrid)]]]))

(defn- render-1toN-card
  [entity-name parent-id subgrid]
  (let [sg-entity  (:entity subgrid)
        sg-name    (name sg-entity)
        body-id    (str "sg-body-" entity-name "-" sg-name)
        return-url (str "/admin/" entity-name "/" parent-id)
        new-url    (when (:actions subgrid)
                     (when (get-in subgrid [:actions :new])
                       (str "/admin/" sg-name "/add-form/" parent-id
                            "?return_url=" (ring-codec/url-encode return-url)
                            "&parent_entity=" entity-name
                            "&active_tab=" sg-name)))]
    [:div.accordion-item.tg-subgrid-1toN
     {:id (str "sg-card-" entity-name "-" sg-name)}
     [:div.accordion-header.d-flex.align-items-center
      [:button.accordion-button.collapsed.py-3
       {:type "button"
        :data-bs-toggle "collapse"
        :data-bs-target (str "#" body-id)
        :aria-expanded "false"
        :aria-controls body-id}
       [:div.d-flex.align-items-center.gap-2.flex-grow-1.min-w-0
        [:div.bg-success-subtle.rounded-2.d-flex.align-items-center.justify-content-center.shadow-sm.flex-shrink-0
         {:style "width: 36px; height: 36px;"}
         [:i.bi.text-success-emphasis.fs-6 {:class (:icon subgrid)}]]
        [:div.min-w-0
         [:div.d-flex.align-items-center.gap-2
          [:span.fw-semibold.text-truncate (:title subgrid)]
          [:span.badge.rounded-pill.bg-success-subtle.text-success-emphasis.fs-7.fw-semibold "1:N"]]
         [:small.text-muted (str (or (:count subgrid) 0) " " (i18n/tr :tabgrid/total-records))]]]]
      (when new-url
        [:a.btn.btn-sm.btn-success.px-3.fw-semibold.text-white.shadow-sm.flex-shrink-0.ms-2.me-3
         {:href new-url :onclick "event.stopPropagation()"}
         [:i.bi.bi-plus.me-1] (i18n/tr :common/new)])]
     [:div.accordion-collapse.collapse
      {:id body-id
       :data-bs-parent (str "#subgrids-" entity-name)}
      [:div.accordion-body.p-0
       (subgrid-pane-body entity-name parent-id subgrid)]]]))

(defn- render-subgrid-card
  [entity-name parent-id subgrid]
  (case (:relationship-type subgrid)
    :many-to-many (render-m2m-card entity-name parent-id subgrid)
    :one-to-one   (render-1to1-card entity-name parent-id subgrid)
    (render-1toN-card entity-name parent-id subgrid)))

(defn render-subgrid-pane
  "Renders the body content of a subgrid for AJAX refresh.
   Used by GET /tabgrid/subgrid-pane endpoint."
  [entity-name parent-id subgrid]
  (subgrid-pane-body entity-name parent-id subgrid :show-all? true))

(defn render-m2m-pane [request entity-name entity-title subgrid parent-id]
  (render-subgrid-pane entity-name parent-id subgrid))

(defn- render-entity-summary [entity-name title fields row actions]
  (let [display-name (or (row-label fields row) title)
        field-map    (field-config-map entity-name)]
    [:div.card.mb-3.shadow-sm.border-0.overflow-hidden.tg-entity-header
     ;; ── Compact header (always visible) ──
     [:div.card-header.border-0.py-3.px-4.d-flex.align-items-center.gap-3
      {:style "background: linear-gradient(135deg, rgba(13,110,253,0.05) 0%, rgba(108,117,125,0.02) 100%);"}
      [:div.d-flex.align-items-center.justify-content-center.rounded-3.shadow-sm.flex-shrink-0
       {:style "width: 40px; height: 40px; background: linear-gradient(135deg, var(--tg-primary) 0%, color-mix(in srgb, var(--tg-primary) 60%, #6610f2) 100%);"}
       [:i.bi.bi-folder2-open.text-white.fs-6]]
      [:div.flex-grow-1.min-w-0
       [:div.fw-bold.ls-tight.text-truncate {:title (str display-name)} (str display-name)]
       [:span.badge.bg-secondary-subtle.text-secondary-emphasis.rounded-pill.fs-7
        (str "#" (get-record-id entity-name row))]]
      [:div.d-flex.gap-2.flex-shrink-0
       (when (:edit actions)
         [:a.btn.btn-primary.btn-sm.px-3.fw-semibold.shadow-sm
          {:href (str "/admin/" entity-name "/edit-form/" (get-record-id entity-name row))}
          [:i.bi.bi-pencil-square.me-1] (i18n/tr :common/edit)])
       (when (:delete actions)
         [:form.d-inline {:method "POST"
                          :action (str "/admin/" entity-name "/delete/" (get-record-id entity-name row))
                          :onsubmit (str "return confirm('" (i18n/tr :confirm/delete) "')")}
          (csrf-field)
          [:button.btn.btn-sm.btn-outline-danger.px-3.fw-semibold
           {:type "submit"}
           [:i.bi.bi-trash3.me-1] (i18n/tr :common/delete)]])]]
     ;; ── Fields grid (always visible) ──
     [:div.card-body.pt-3.pb-4.px-4.border-top
      [:div.row.g-3
       (for [[field-id label] fields
             :let [fcfg (get field-map field-id)
                   val (get row field-id)
                   icon (field-type-icon (:type fcfg))
                   color (field-type-color (:type fcfg))]]
         [:div.col-12.col-md-6
          [:div.border.rounded-3.p-3.h-100.field-card-hover
           [:div.d-flex.align-items-center.gap-2.mb-1
            [:i.bi {:class [icon color] :style "font-size: 0.8rem;"}]
            [:div.text-uppercase.text-muted.fs-7.fw-semibold label]]
           [:div.fs-6 {:style "min-height: 1.5em; word-break: break-word;"} (display-value fcfg val)]]])]]]))

(defn- tabgrid-js [entity-name search-id subgrids-acc-id]
  [:script
   (str
    "(function(){"
    ;; ── Ctrl+K shortcut ──
    "document.addEventListener('keydown',function(e){"
    "if((e.ctrlKey||e.metaKey)&&e.key==='k'){"
    "e.preventDefault();"
    "var s=document.getElementById('" search-id "');"
    "if(s){s.focus();s.select();}"
    "}"
    "});"
    ;; ── Keyboard nav in record list ──
    "document.getElementById('" search-id "').addEventListener('keydown',function(e){"
    "var list=document.getElementById('record-list-" entity-name "');"
    "var items=Array.from(list.querySelectorAll('.list-group-item[data-id]:not([style*=\"display: none\"])'));"
    "var cur=items.findIndex(function(i){return i===document.activeElement||i===e.target.closest('.list-group-item');});"
    "if(e.key==='ArrowDown'){e.preventDefault();var n=cur<items.length-1?cur+1:0;items[n].focus();}"
    "if(e.key==='ArrowUp'){e.preventDefault();var p=cur>0?cur-1:items.length-1;items[p].focus();}"
    "if(e.key==='Enter'&&document.activeElement.classList.contains('list-group-item')){"
    "document.activeElement.click();}"
    "});"
    ;; ── Mobile auto-scroll to detail ──
    "var dt=document.querySelector('.tg-entity-header');"
    "if(dt&&window.innerWidth<768){"
    "setTimeout(function(){dt.scrollIntoView({behavior:'smooth',block:'start'});},150);"
    "}"
    ;; ── Subgrid persistent search ──
    "function filterSubgrid(key){"
    "var tbl=document.querySelector('.tg-sg-table[data-sg-key=\"'+key+'\"]');"
    "if(!tbl)return;"
    "var input=document.querySelector('.tg-sg-search[data-sg-key=\"'+key+'\"]');"
    "var clear=document.querySelector('.tg-sg-clear[data-sg-key=\"'+key+'\"]');"
    "var countEl=document.querySelector('.tg-sg-count[data-sg-key=\"'+key+'\"]');"
    "var q=(input.value||'').toLowerCase().trim();"
    "var rows=Array.from(tbl.querySelectorAll('tbody tr'));"
    "var shown=0;"
    "rows.forEach(function(r){"
    "var txt=r.textContent.toLowerCase();"
    "var match=!q||txt.indexOf(q)!==-1;"
    "r.style.display=match?'':'none';"
    "if(match)shown++;"
    "});"
    "if(clear)clear.style.display=q?'':'none';"
    "if(countEl){"
    "if(q){countEl.textContent=shown+'/'+rows.length;}"
    "else{countEl.textContent='';}"
    "}"
    "}"
    "function initSgSearch(root){"
    "(root||document).querySelectorAll('.tg-sg-search').forEach(function(input){"
    "var key=input.getAttribute('data-sg-key');"
    "var saved=sessionStorage.getItem('sgf_'+key);"
    "if(saved){input.value=saved;}"
    "filterSubgrid(key);"
    "input.addEventListener('input',function(){"
    "sessionStorage.setItem('sgf_'+key,input.value);"
    "filterSubgrid(key);"
    "});"
    "});"
    "(root||document).querySelectorAll('.tg-sg-clear').forEach(function(btn){"
    "btn.addEventListener('click',function(){"
    "var key=btn.getAttribute('data-sg-key');"
    "var input=document.querySelector('.tg-sg-search[data-sg-key=\"'+key+'\"]');"
    "if(input){input.value='';sessionStorage.removeItem('sgf_'+key);filterSubgrid(key);input.focus();}"
    "});"
    "});"
    "}"
    "initSgSearch();"
    ;; ── Expand subgrid accordion requested via ?active_tab= (after save/delete/link) ──
    "var at=location.search.match(/[?&]active_tab=([^&]+)/);"
    "if(at){var atName=decodeURIComponent(at[1]);"
    "var sgPanel=document.getElementById('sg-body-" entity-name "-'+(atName||''));"
    "if(sgPanel&&!sgPanel.classList.contains('show')){"
    "if(typeof bootstrap!=='undefined'&&bootstrap.Collapse){"
    "bootstrap.Collapse.getOrCreateInstance(sgPanel,{toggle:false}).show();"
    "}else{sgPanel.classList.add('show');}"
    "}"
    "}"
    ;; ── Auto-expand accordion on fragment navigation ──
    "var hash=window.location.hash;"
    "if(hash&&hash.indexOf('sg-row-')!==-1){"
    "var target=document.querySelector(hash);"
    "if(target){"
    "var collapse=target.closest('.accordion-collapse');"
    "if(collapse&&!collapse.classList.contains('show')){"
    "function doExpand(){if(typeof bootstrap!=='undefined'&&bootstrap.Collapse){bootstrap.Collapse.getOrCreateInstance(collapse,{toggle:false}).show();}}"
    "if(typeof bootstrap!=='undefined'){doExpand();}else{document.addEventListener('DOMContentLoaded',doExpand);}"
    "}"
    "setTimeout(function(){target.scrollIntoView({behavior:'smooth',block:'center'});},300);"
    "}"
    "setTimeout(function(){history.replaceState(null,'',window.location.pathname+window.location.search);},2500);"
    "}"
    "})()")])

(defn render-tabgrid [request entity-name title fields rows all-rows actions subgrids]
  (let [selected-id  (or (some-> (get-in request [:params :id]) str)
                         (when-let [row (first rows)]
                           (str (get-record-id entity-name row))))
        selected-row (some #(when (= (str (get-record-id entity-name %)) selected-id) %) rows)
        search-id    (str "record-list-" entity-name "-search")
        acc-id       (str "subgrids-" entity-name)]
    [:div.tabgrid-container
     ;; ── Scroll selected into view ──
     [:script "(function(){
       var el=document.querySelector('.list-group-item.active');
       if(el){var c=el.closest('.tg-list-scroll');
       if(c){var top=el.offsetTop-c.offsetTop-c.clientHeight/2+el.clientHeight/2;
       c.scrollTop=Math.max(0,top);}}
     })()"]
     ;; ── Breadcrumb ──
     [:div.mb-2
      [:nav.breadcrumb-nav
       [:ol.breadcrumb.mb-0
        [:li.breadcrumb-item
         [:a.text-decoration-none {:href "/"} (i18n/tr :breadcrumb/home)]]
        [:li.breadcrumb-item.active {:aria-current "page"} title]]]]
     ;; ── Entity heading ──
     [:div.d-flex.align-items-center.gap-2.mb-3
      [:h3.fw-bold.mb-0.ls-tight title]
      [:span.text-muted.fs-7 (str "(" (count all-rows) ")")]]
     ;; ── Main layout ──
     [:div.row.g-4
      [:div.col-12.col-xl-4
       (render-record-list entity-name fields all-rows selected-id actions)]
      [:div.col-12.col-xl-8.tg-detail-col
       (if selected-row
         [:div
          (render-entity-summary entity-name title fields selected-row actions)
          (when (seq subgrids)
            [:div.mt-4
             [:h6.fw-bold.text-uppercase.text-muted.fs-7.mb-2.px-1
              (i18n/tr :subgrid/relationships {:count (count subgrids)})]
             [:div.accordion.tg-subgrid-accordion {:id acc-id}
              (for [subgrid subgrids]
                ^{:key (str entity-name "-" (name (:entity subgrid)))}
                (render-subgrid-card entity-name selected-id subgrid))]])]
         ;; ── Empty state: no record selected ──
         [:div.card.shadow-sm.border-0.overflow-hidden
          [:div.card-body.text-center.py-5.tg-empty-state
           [:div.d-inline-flex.align-items-center.justify-content-center.rounded-3.bg-body-tertiary.mb-3
            {:style "width: 80px; height: 80px;"}
            [:i.bi.bi-cursor.text-body-tertiary {:style "font-size: 2rem;"}]]
           [:h5.fw-semibold.text-muted (i18n/tr :tabgrid/no-record-selected)]
           [:p.text-muted.mb-0 (i18n/tr :tabgrid/select-hint)]]])]]
     ;; ── JS: Ctrl+K, keyboard nav, mobile auto-scroll ──
     (tabgrid-js entity-name search-id acc-id)]))
