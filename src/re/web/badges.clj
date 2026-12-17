(ns re.web.badges
  "Badges de estatus compartidos por el panel y los reportes.

   `estatus-cell-fn` devuelve un cell-fn para `grid/build-report`: el valor de
   la fila se queda como texto plano (así lo exportan CSV y PDF) y solo en HTML
   se pinta como badge."
  (:require
   [clojure.string :as str]))

(def estatus-class
  "Clase de Bootstrap 5 por valor de estatus."
  {"disponible"     "bg-success"
   "reservado"      "bg-warning text-dark"
   "vendido"        "bg-primary"
   "arrendado"      "bg-info text-dark"
   "baja"           "bg-dark"
   "programada"     "bg-secondary"
   "confirmada"     "bg-primary"
   "realizada"      "bg-success"
   "cancelada"      "bg-danger"
   "pendiente"      "bg-warning text-dark"
   "aceptada"       "bg-success"
   "rechazada"      "bg-danger"
   "contrapropuesta" "bg-info text-dark"
   "borrador"       "bg-secondary"
   "activo"         "bg-success"
   "finalizado"     "bg-primary"
   "cancelado"      "bg-danger"
   "pagado"         "bg-success"
   "vencido"        "bg-danger"})

(defn estatus-badge
  "Hiccup del badge para `v`; nil si el estatus no tiene color asignado.
   Acepta el valor tal cual viene de la BD o ya capitalizado."
  [v]
  (let [s (str v)]
    (when-let [cls (estatus-class (str/lower-case s))]
      [:span {:class (str "badge rounded-pill " cls)}
       (str/capitalize s)])))

(defn estatus-cell-fn
  "cell-fn de `grid/build-report` para la columna `k`."
  [k]
  (fn [row]
    (or (estatus-badge (get row k))
        [:span (str (get row k ""))])))
