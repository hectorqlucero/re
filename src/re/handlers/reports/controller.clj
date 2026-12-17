(ns re.handlers.reports.controller
  (:require
   [re.handlers.reports.model :as model]
   [re.handlers.reports.view :as view]
   [re.layout :refer [application]]
   [re.models.util :refer [get-session-id]]))

(defn users
  [request]
  (let [title "Reporte de usuarios"
        ok (get-session-id request)
        js nil
        rows (model/get-users)
        content (view/users request title rows)]
    (application request title ok js content)))

(defn audit-log
  [request]
  (let [title "Reporte de auditoría"
        ok (get-session-id request)
        js nil
        rows (model/get-audit-log)
        content (view/audit-log request title rows)]
    (application request title ok js content)))

;; ---------------------------------------------------------------------------
;; Reportes de inmobiliaria
;; ---------------------------------------------------------------------------

(defn propiedades
  [request]
  (let [title "Reporte de propiedades"
        ok (get-session-id request)
        js nil
        rows (model/get-propiedades)
        content (view/propiedades request title rows)]
    (application request title ok js content)))

(defn clientes
  [request]
  (let [title "Reporte de clientes"
        ok (get-session-id request)
        js nil
        rows (model/get-clientes)
        content (view/clientes request title rows)]
    (application request title ok js content)))

(defn citas
  [request]
  (let [title "Reporte de citas"
        ok (get-session-id request)
        js nil
        rows (model/get-citas)
        content (view/citas request title rows)]
    (application request title ok js content)))

(defn ofertas
  [request]
  (let [title "Reporte de ofertas"
        ok (get-session-id request)
        js nil
        rows (model/get-ofertas)
        content (view/ofertas request title rows)]
    (application request title ok js content)))

(defn contratos
  [request]
  (let [title "Reporte de contratos"
        ok (get-session-id request)
        js nil
        rows (model/get-contratos)
        content (view/contratos request title rows)]
    (application request title ok js content)))

(defn pagos
  [request]
  (let [title "Reporte de pagos"
        ok (get-session-id request)
        js nil
        rows (model/get-pagos)
        content (view/pagos request title rows)]
    (application request title ok js content)))
