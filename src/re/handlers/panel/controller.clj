(ns re.handlers.panel.controller
  "Panel de la inmobiliaria: la página y los movimientos rápidos que se hacen
   desde ella (registrar cliente, agendar cita, registrar oferta y cambiar el
   estatus de citas/ofertas) sin recorrer los grids de /admin."
  (:require
   [clojure.string :as str]
   [re.handlers.panel.model :as model]
   [re.handlers.panel.view :as view]
   [re.i18n.core :as i18n]
   [re.layout :refer [application]]
   [re.models.util :refer [get-session-id]]
   [ring.util.response :refer [redirect]]))

(def ^:private cita-estatus
  #{"programada" "confirmada" "realizada" "cancelada"})

(def ^:private oferta-estatus
  #{"pendiente" "aceptada" "rechazada" "contrapropuesta"})

(defn- error-flash
  [msg]
  {:type :error :msg msg})

(defn- param
  "Valor (recortado, siempre string) de un parámetro del form o del query."
  [params k]
  (str/trim (str (or (get params (name k)) (get params k) ""))))

(defn- blank-param?
  [params k]
  (str/blank? (param params k)))

(defn- parse-id
  [v]
  (try
    (let [n (Long/parseLong (str/trim (str v)))]
      (when (pos? n) n))
    (catch Exception _ nil)))

(defn- parse-number
  "Número a partir de '3,100,000', '$3100000' o '3100000.50'."
  [v]
  (let [clean (str/replace (str v) #"[^0-9.\-]" "")]
    (when-not (str/blank? clean)
      (try (Double/parseDouble clean) (catch Exception _ nil)))))

(defn- save-error
  [e]
  (let [msg (str (.getMessage e))]
    (cond
      (re-find #"(?i)unique" msg) (i18n/tr :db/database-unique)
      (re-find #"(?i)not null" msg) (i18n/tr :db/database-not-null)
      :else (i18n/tr :error/database))))

;; ---------------------------------------------------------------------------
;; página
;; ---------------------------------------------------------------------------

(defn main
  ([request] (main request nil))
  ([request flash]
   (let [title (i18n/tr :panel/title)
         ok (get-session-id request)
         data (model/dashboard-data)
         content (view/main title data flash)]
     (application request title ok nil content))))

(defn- run-and-redirect
  "Ejecuta un movimiento y regresa al panel. Si falla, se queda en el panel
   mostrando el motivo en vez de una página de error."
  [request f]
  (try
    (f)
    (redirect "/panel")
    (catch Exception e
      (main request (error-flash (save-error e))))))
;; ---------------------------------------------------------------------------
;; altas rápidas
;; ---------------------------------------------------------------------------

(defn nuevo-cliente
  [request]
  (let [params (:params request)]
    (if (blank-param? params :nombre)
      (main request (error-flash (i18n/tr :validation/required {:field (i18n/tr :form/name)})))
      (run-and-redirect request #(model/crear-cliente! params)))))

(defn nueva-cita
  [request]
  (let [params (:params request)]
    (cond
      (blank-param? params :cliente_id)
      (main request (error-flash (i18n/tr :validation/required {:field (i18n/tr :panel/client)})))

      (blank-param? params :fecha)
      (main request (error-flash (i18n/tr :validation/required {:field (i18n/tr :form/date)})))

      :else
      (run-and-redirect request #(model/crear-cita! params)))))

(defn nueva-oferta
  [request]
  (let [params (:params request)
        monto (parse-number (param params :monto))]
    (cond
      (blank-param? params :cliente_id)
      (main request (error-flash (i18n/tr :validation/required {:field (i18n/tr :panel/client)})))

      (blank-param? params :propiedad_id)
      (main request (error-flash (i18n/tr :validation/required {:field (i18n/tr :panel/property)})))

      (nil? monto)
      (main request (error-flash (i18n/tr :panel/bad-amount)))

      :else
      (run-and-redirect request #(model/crear-oferta! (assoc params "monto" monto))))))

;; ---------------------------------------------------------------------------
;; mover estatus
;; ---------------------------------------------------------------------------

(defn cita-estado
  [request]
  (let [params (:params request)
        id (parse-id (param params :id))
        estatus (param params :estatus)]
    (if (and id (contains? cita-estatus estatus))
      (run-and-redirect request #(model/actualizar-cita! id estatus))
      (main request (error-flash (i18n/tr :panel/bad-status))))))

(defn oferta-estado
  [request]
  (let [params (:params request)
        id (parse-id (param params :id))
        estatus (param params :estatus)]
    (if (and id (contains? oferta-estatus estatus))
      (run-and-redirect request #(model/actualizar-oferta! id estatus))
      (main request (error-flash (i18n/tr :panel/bad-status))))))
