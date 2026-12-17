(ns re.routes.proutes
  (:require
   [compojure.core :refer [defroutes GET POST]]
   [re.handlers.dashboard.controller :as dashboard]
   [re.handlers.panel.controller :as panel]
   [re.handlers.reports.controller :as reports]))

;; All CRUD routes now handled by parameter-driven engine
;; Add custom non-CRUD routes here if needed

(defroutes proutes
  ;; Dashboard
  (GET "/dashboard" req (dashboard/main req))
  ;; Panel de la inmobiliaria (agenda + movimientos rápidos)
  (GET "/panel" req (panel/main req))
  (POST "/panel/cliente" req (panel/nuevo-cliente req))
  (POST "/panel/cita" req (panel/nueva-cita req))
  (POST "/panel/oferta" req (panel/nueva-oferta req))
  (POST "/panel/cita-estado" req (panel/cita-estado req))
  (POST "/panel/oferta-estado" req (panel/oferta-estado req))
  ;; System reports
  (GET "/reports/users" req (reports/users req))
  (GET "/reports/audit-log" req (reports/audit-log req))
  (GET "/reports/propiedades" req (reports/propiedades req))
  (GET "/reports/clientes" req (reports/clientes req))
  (GET "/reports/citas" req (reports/citas req))
  (GET "/reports/ofertas" req (reports/ofertas req))
  (GET "/reports/contratos" req (reports/contratos req))
  (GET "/reports/pagos" req (reports/pagos req)))
