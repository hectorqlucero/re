(ns re.routes.proutes
  (:require
   [compojure.core :refer [defroutes GET POST]]
   [re.handlers.dashboard.controller :as dashboard]
   [re.handlers.reports.controller :as reports]))

;; All CRUD routes now handled by parameter-driven engine
;; Add custom non-CRUD routes here if needed

(defroutes proutes
  ;; Dashboard
  (GET "/dashboard" req (dashboard/main req))
  ;; System reports
  (GET "/reports/users" req (reports/users req))
  (GET "/reports/audit-log" req (reports/audit-log req)))
