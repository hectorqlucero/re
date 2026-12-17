(ns re.handlers.panel.view
  "Vista del panel: agenda del día, pipeline comercial y altas rápidas.

   Un solo lugar para mover lo que necesita un posible cliente (información,
   compra, renta) sin recorrer los grids de administración."
  (:require
   [clojure.string :as str]
   [re.i18n.core :as i18n]
   [re.web.badges :as badges]
   [re.web.csrf :refer [csrf-field]]))

;; ---------------------------------------------------------------------------
;; helpers
;; ---------------------------------------------------------------------------

(defn- today-str
  []
  (str (java.time.LocalDate/now)))

(defn- money
  [n]
  (if (number? n)
    (str "$" (format "%,.0f" (double n)))
    "—"))

(defn- client-name
  "Nombre completo venga de la fila de `citas`/`ofertas` o de `clientes`."
  [row]
  (str/trim (str (or (:cliente_nombre row) (:nombre row) "")
                 " "
                 (or (:cliente_apellidos row) (:apellidos row) ""))))

(defn- badge
  "Badge de estatus; si el valor no tiene color asignado cae en uno neutro."
  [estatus]
  (or (badges/estatus-badge estatus)
      [:span {:class "badge rounded-pill bg-secondary"}
       (str/capitalize (or estatus ""))]))

(defn- alert
  [flash]
  (when flash
    (let [error? (= :error (:type flash))]
      [:div {:class (str "alert py-2 mb-3 " (if error? "alert-danger" "alert-success"))}
       [:i {:class (str "bi " (if error? "bi-exclamation-triangle-fill" "bi-check-circle-fill")
                        " me-2")}]
       (:msg flash)])))

(defn- kpi-card
  [{:keys [label value icon href]}]
  [:div.col-6.col-md-4.col-xl-2
   [:a {:href href :class "text-decoration-none"}
    [:div {:class "card h-100 shadow-sm"}
     [:div {:class "card-body py-3 text-center"}
      [:div {:class "fs-4 fw-bold text-primary"} value]
      [:div {:class "small text-muted mt-1"}
       [:i {:class (str "bi " icon " me-1")}]
       label]]]]])

(defn- section-title
  [icon title right]
  [:div {:class "d-flex align-items-center justify-content-between mb-2"}
   [:h5 {:class "mb-0 fw-semibold"}
    [:i {:class (str "bi " icon " me-2 text-primary")}]
    title]
   (when right right)])

(defn- panel
  [icon title right body]
  [:div {:class "card border-0 shadow-sm h-100"}
   [:div {:class "card-header bg-white"}
    (section-title icon title right)]
   body])

;; ---------------------------------------------------------------------------
;; campos de formulario
;; ---------------------------------------------------------------------------

(defn- text-field
  [{:keys [id label type value placeholder required?]}]
  [:div {:class "mb-2"}
   [:label {:class "form-label small fw-semibold mb-1" :for id}
    label (when required? [:span {:class "text-danger ms-1"} "*"])]
   [:input {:id id
            :name id
            :type (or type "text")
            :class "form-control form-control-sm"
            :value (or value "")
            :placeholder (or placeholder "")}]])

(defn- select-field
  [{:keys [id label options value-key label-fn required?]}]
  [:div {:class "mb-2"}
   [:label {:class "form-label small fw-semibold mb-1" :for id}
    label (when required? [:span {:class "text-danger ms-1"} "*"])]
   [:select {:id id :name id :class "form-select form-select-sm"}
    [:option {:value ""} "--"]
    (for [o options]
      [:option {:value (str (get o value-key))} (label-fn o)])]])

(defn- submit-btn
  [label icon]
  [:div {:class "d-grid mt-1"}
   [:button {:type "submit" :class "btn btn-primary btn-sm"}
    [:i {:class (str "bi " icon " me-1")}]
    label]])

(defn- status-form
  "Formulario inline de un solo clic para mover el estatus de una cita u oferta."
  [action id estatus icon label btn-class]
  [:form {:method "POST" :action action :class "d-inline"}
   (csrf-field)
   [:input {:type "hidden" :name "id" :value (str id)}]
   [:input {:type "hidden" :name "estatus" :value estatus}]
   [:button {:type "submit" :class (str "btn btn-sm " btn-class) :title label}
    [:i {:class (str "bi bi-" icon " me-1")}]
    label]])

;; ---------------------------------------------------------------------------
;; encabezado + tarjetas
;; ---------------------------------------------------------------------------

(defn- kpis-row
  [kpis]
  [:div.row.g-3.mb-3
   (kpi-card {:label (i18n/tr :panel/kpi-properties) :value (:propiedades kpis)
              :icon "bi bi-house-door" :href "/admin/propiedades"})
   (kpi-card {:label (i18n/tr :panel/kpi-citas) :value (:citas-hoy kpis)
              :icon "bi bi-calendar-check" :href "/admin/citas"})
   (kpi-card {:label (i18n/tr :panel/kpi-ofertas) :value (:ofertas kpis)
              :icon "bi bi-tag" :href "/admin/ofertas"})
   (kpi-card {:label (i18n/tr :panel/kpi-clientes) :value (:clientes kpis)
              :icon "bi bi-people" :href "/admin/clientes"})
   (kpi-card {:label (i18n/tr :panel/kpi-contratos) :value (:contratos kpis)
              :icon "bi bi-file-earmark-text" :href "/admin/contratos"})
   (kpi-card {:label (i18n/tr :panel/kpi-cobrar) :value (:por-cobrar kpis)
              :icon "bi bi-cash-coin" :href "/admin/pagos"})])

;; ---------------------------------------------------------------------------
;; agenda
;; ---------------------------------------------------------------------------

(defn- agenda-row
  [cita]
  (let [hoy (today-str)
        atrasada? (neg? (compare (:fecha cita) hoy))]
    [:tr
     [:td {:class "text-nowrap"}
      [:div {:class "fw-semibold" :style "font-size:.9rem"} (:fecha cita)]
      [:div {:class "text-muted" :style "font-size:.8rem"} (or (:hora cita) "—")]
      (when atrasada?
        [:span {:class "badge bg-danger rounded-pill mt-1"}
         (i18n/tr :panel/overdue)])]
     [:td
      [:a {:href (str "/admin/citas/edit-form/" (:id cita))} (client-name cita)]
      (when (:propiedad cita)
        [:div {:class "text-muted small"}
         [:i {:class "bi bi-house me-1"}]
         (:propiedad cita)])]
     [:td {:class "text-end text-nowrap"}
      (status-form "/panel/cita-estado" (:id cita) "realizada" "check2"
                   (i18n/tr :panel/done) "btn-outline-success")
      " "
      (status-form "/panel/cita-estado" (:id cita) "cancelada" "x-lg"
                   (i18n/tr :common/cancel) "btn-outline-danger")]]))

(defn- agenda-panel
  [citas]
  (panel "bi bi-calendar2-week"
         (i18n/tr :panel/agenda)
         [:a {:href "/admin/citas" :class "small"}
          (i18n/tr :panel/view-all)]
         [:div {:class "p-0"}
          (if (empty? citas)
            [:div {:class "text-center text-muted py-4"}
             [:i {:class "bi bi-calendar-x fs-3 d-block mb-1"}]
             (i18n/tr :panel/no-citas)]
            [:div {:class "table-responsive"}
             [:table {:class "table table-hover align-middle mb-0"}
              [:thead {:class "table-light"}
               [:tr
                [:th (i18n/tr :form/date)]
                [:th (i18n/tr :panel/client)]
                [:th {:class "text-end"} (i18n/tr :common/actions)]]]
              [:tbody (map agenda-row citas)]]])]))

;; ---------------------------------------------------------------------------
;; ofertas por decidir
;; ---------------------------------------------------------------------------

(defn- oferta-row
  [oferta]
  [:tr
   [:td
    [:a {:href (str "/admin/ofertas/edit-form/" (:id oferta))} (client-name oferta)]
    [:div {:class "text-muted small"}
     [:i {:class "bi bi-house me-1"}]
     (:propiedad oferta)]]
   [:td {:class "text-end text-nowrap"}
    [:div {:class "fw-semibold"} (money (:monto oferta))]
    [:div {:class "text-muted small"} (:fecha_oferta oferta)]]
   [:td {:class "text-end text-nowrap"}
    (status-form "/panel/oferta-estado" (:id oferta) "aceptada" "hand-thumbs-up"
                 (i18n/tr :panel/accept) "btn-outline-success")
    " "
    (status-form "/panel/oferta-estado" (:id oferta) "rechazada" "hand-thumbs-down"
                 (i18n/tr :panel/reject) "btn-outline-danger")]])

(defn- ofertas-panel
  [ofertas]
  (panel "bi bi-tags"
         (i18n/tr :panel/ofertas)
         [:a {:href "/admin/ofertas" :class "small"}
          (i18n/tr :panel/view-all)]
         [:div {:class "p-0"}
          (if (empty? ofertas)
            [:div {:class "text-center text-muted py-4"}
             [:i {:class "bi bi-emoji-smile fs-3 d-block mb-1"}]
             (i18n/tr :panel/no-ofertas)]
            [:div {:class "table-responsive"}
             [:table {:class "table table-hover align-middle mb-0"}
              [:thead {:class "table-light"}
               [:tr
                [:th (i18n/tr :panel/client)]
                [:th {:class "text-end"} (i18n/tr :form/amount)]
                [:th {:class "text-end"} (i18n/tr :common/actions)]]]
              [:tbody (map oferta-row ofertas)]]])]))

;; ---------------------------------------------------------------------------
;; altas rápidas
;; ---------------------------------------------------------------------------

(defn- form-cliente
  []
  [:form {:method "POST" :action "/panel/cliente" :class "card border-0 shadow-sm h-100"}
   [:div {:class "card-header bg-white"}
    (section-title "bi bi-person-plus" (i18n/tr :panel/new-client) nil)]
   [:div {:class "card-body"}
    (csrf-field)
    (text-field {:id "nombre" :label (i18n/tr :form/name) :required? true
                 :placeholder "María Elena"})
    (text-field {:id "apellidos" :label (i18n/tr :users/lastname) :placeholder "Pérez Ramos"})
    (select-field {:id "tipo" :label (i18n/tr :panel/type)
                   :options [{:v "comprador"} {:v "arrendatario"}
                             {:v "inversionista"} {:v "proveedor"}]
                   :value-key :v
                   :label-fn (fn [o] (str/capitalize (:v o)))})
    (text-field {:id "telefono" :label (i18n/tr :form/phone) :type "tel"
                 :placeholder "656 123 4567"})
    (text-field {:id "email" :label (i18n/tr :form/email) :type "email"
                 :placeholder "cliente@ejemplo.com"})
    (submit-btn (i18n/tr :common/add) "bi-plus-lg")]])

(defn- form-cita
  [clientes propiedades]
  [:form {:method "POST" :action "/panel/cita" :class "card border-0 shadow-sm h-100"}
   [:div {:class "card-header bg-white"}
    (section-title "bi bi-calendar-plus" (i18n/tr :panel/new-cita) nil)]
   [:div {:class "card-body"}
    (csrf-field)
    (select-field {:id "cliente_id" :label (i18n/tr :panel/client) :required? true
                   :options clientes :value-key :id :label-fn client-name})
    (select-field {:id "propiedad_id" :label (i18n/tr :panel/property)
                   :options propiedades :value-key :id :label-fn :titulo})
    (text-field {:id "fecha" :label (i18n/tr :form/date) :type "date" :required? true
                 :value (today-str)})
    (text-field {:id "hora" :label (i18n/tr :panel/time) :type "time" :value "10:00"})
    (text-field {:id "notas" :label (i18n/tr :form/notes)
                 :placeholder "Ver casa en Flores Magón"})
    (submit-btn (i18n/tr :panel/new-cita) "bi-calendar-check")]])

(defn- form-oferta
  [clientes propiedades]
  [:form {:method "POST" :action "/panel/oferta" :class "card border-0 shadow-sm h-100"}
   [:div {:class "card-header bg-white"}
    (section-title "bi bi-cash-stack" (i18n/tr :panel/new-oferta) nil)]
   [:div {:class "card-body"}
    (csrf-field)
    (select-field {:id "cliente_id" :label (i18n/tr :panel/client) :required? true
                   :options clientes :value-key :id :label-fn client-name})
    (select-field {:id "propiedad_id" :label (i18n/tr :panel/property) :required? true
                   :options propiedades :value-key :id :label-fn :titulo})
    (text-field {:id "monto" :label (i18n/tr :form/amount) :type "number" :required? true
                 :placeholder "3100000"})
    (text-field {:id "notas" :label (i18n/tr :form/notes) :placeholder "Oferta sujeta a crédito"})
    (submit-btn (i18n/tr :panel/new-oferta) "bi-send")]])

;; ---------------------------------------------------------------------------
;; propiedades
;; ---------------------------------------------------------------------------

(defn- propiedad-datos
  [p]
  (->> [(when (:recamaras p) (str (:recamaras p) " " (i18n/tr :panel/bedrooms)))
        (when (:banos p) (str (:banos p) " " (i18n/tr :panel/baths)))
        (when (:metros_construccion p) (str (:metros_construccion p) " m²"))]
       (remove nil?)
       (str/join " · ")))

(defn- propiedad-card
  [p]
  [:div.col-sm-6.col-lg-4
   [:div {:class "card h-100 border-0 shadow-sm"}
    [:div {:class "card-body"}
     [:div {:class "d-flex justify-content-between align-items-start gap-2 mb-1"}
      [:h6 {:class "card-title mb-0"} (:titulo p)]
      (badge (:estatus p))]
     [:div {:class "text-muted small mb-2"}
      [:i {:class "bi bi-geo-alt me-1"}]
      (str (or (:colonia p) "")
           (when (:codigo_postal p) (str " · C.P. " (:codigo_postal p))))]
     [:div {:class "d-flex justify-content-between align-items-center"}
      [:div
       [:span {:class "fw-bold text-primary"} (money (:precio p))]
       (when (= "renta" (:operacion p))
         [:span {:class "text-muted small"} "/mes"])]
      [:span {:class "badge bg-light text-dark border"}
       (or (:agente p) (i18n/tr :panel/no-agent))]]
     (when (seq (propiedad-datos p))
       [:div {:class "small text-muted mt-2"} (propiedad-datos p)])
     [:div {:class "d-flex justify-content-between align-items-center mt-3"}
      [:span {:class "badge bg-body-tertiary text-body-secondary border"}
       (str/capitalize (or (:tipo p) (:operacion p) ""))]
      [:a {:class "btn btn-outline-secondary btn-sm"
           :href (str "/admin/propiedades/edit-form/" (:id p))}
       [:i {:class "bi bi-box-arrow-up-right me-1"}]
       (i18n/tr :common/edit)]]]]])

(defn- propiedades-panel
  [propiedades]
  (list
   (section-title "bi bi-buildings"
                  (i18n/tr :panel/available)
                  [:a {:href "/admin/propiedades" :class "small"}
                   (i18n/tr :panel/view-all)])
   [:div.row.g-3
    (if (empty? propiedades)
      [:div.col-12
       [:div {:class "text-center text-muted py-4"}
        [:i {:class "bi bi-house-x fs-3 d-block mb-1"}]
        (i18n/tr :panel/no-propiedades)]]
      (map propiedad-card propiedades))]))

;; ---------------------------------------------------------------------------
;; página
;; ---------------------------------------------------------------------------

(defn main
  [title data flash]
  [:div.container-fluid
   [:div {:class "d-flex align-items-center justify-content-between mb-3"}
    [:div
     [:h2 {:class "mb-0 fw-bold"} title]
     [:div {:class "text-muted small"}
      (str (i18n/tr :date/today) ": " (today-str))]]
    [:a {:class "btn btn-outline-secondary btn-sm" :href "/dashboard"}
     [:i {:class "bi bi-speedometer2 me-1"}]
     (i18n/tr :panel/legacy-dashboard)]]
   (alert flash)
   (kpis-row (:kpis data))
   [:div.row.g-3.mb-3
    [:div.col-lg-7 (agenda-panel (:agenda data))]
    [:div.col-lg-5 (ofertas-panel (:ofertas data))]]
   [:div {:class "d-flex align-items-center mb-2"}
    [:h5 {:class "mb-0 fw-semibold"}
     [:i {:class "bi bi-lightning-charge me-2 text-primary"}]
     (i18n/tr :panel/quick)]]
   [:div.row.g-3.mb-3
    [:div.col-md-4 (form-cliente)]
    [:div.col-md-4 (form-cita (:clientes data) (:propiedades-opts data))]
    [:div.col-md-4 (form-oferta (:clientes data) (:propiedades-opts data))]]
   (propiedades-panel (:propiedades data))])
