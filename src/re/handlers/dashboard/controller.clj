(ns re.handlers.dashboard.controller
  (:require
   [re.handlers.dashboard.model :as model]
   [re.handlers.dashboard.view :as view]
   [re.i18n.core :as i18n]
   [re.layout :refer [application]]
   [re.models.util :refer [get-session-id]]))

(defn main
  [request]
  (let [title (i18n/tr :layout/home)
        ok (get-session-id request)
        js nil
        stats (model/get-stats)
        content (view/main title stats)]
    (application request title ok js content)))
