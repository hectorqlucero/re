(ns re.handlers.reports.view
  (:require
   [re.models.grid :refer [build-report]]
   [clojure.string :as str]
   [clojure.edn :as edn]
   [re.web.badges :as badges]))

(def ^:private users-fields
  (array-map
   :username "Usuario"
   :firstname "Nombre"
   :lastname "Apellido"
   :dob_formatted "Fecha de Nacimiento"
   :phone "Telefono"
   :cell "Celular"
   :fax "Fax"
   :level_formatted "Nivel"
   :active_formatted "Status"))

(defn users
  [request title rows]
  (build-report request title rows "users-report" users-fields))

;; ---------------------------------------------------------------------------
;; Audit log row formatting
;; ---------------------------------------------------------------------------

(def ^:private audit-log-fields
  (array-map
   :entity "Entidad"
   :operation "Operación"
   :user_name "Modificado por"
   :data_text "Datos"
   :timestamp "Fecha/Hora"))

(def ^:private internal-keys
  #{:id :return_url :active_tab :edited_id :edited
    :__anti-forgery-token :anti-forgery-token
    :created_by :created_at :modified_by :modified_at
    :entity :file :file-column})

(defn- is-file-upload?
  "True if v is a Ring file-upload map (has :tempfile, :filename, etc.)."
  [v]
  (and (map? v)
       (contains? v :tempfile)
       (contains? v :filename)
       (contains? v :size)))

(defn- skip-value?
  "Returns true for values that should not appear in the display."
  [v]
  (or (nil? v)
      (and (string? v) (str/blank? v))
      (and (number? v) (zero? v))
      (instance? java.io.File v)
      (is-file-upload? v)))

(defn- clean-data-pairs
  "Removes internal keys, empty values, and file blobs from a data map.
   Returns a sequence of [key value] pairs sorted by key name."
  [data]
  (when (map? data)
    (sort-by (comp str/lower-case name first)
             (remove (fn [[k v]]
                       (or (internal-keys k)
                           (skip-value? v)))
                     data))))

(defn- format-label
  "Converts a keyword to a human label: :estado_id -> 'Estado Id'"
  [k]
  (->> (str/split (name k) #"_")
       (map str/capitalize)
       (str/join " ")))

(defn- display-value
  "Formats a single value for display."
  [v]
  (cond
    (string? v) v
    (keyword? v) (name v)
    :else (pr-str v)))

(defn- parse-audit-data
  "Safely reads an audit-log data string.
   Handles #object[...] tags left by pr-str on File objects
   by replacing them with nil before parsing."
  [s]
  (when (and s (not (str/blank? (str s))))
    (try
      (edn/read-string s)
      (catch Exception _
        (try
          (let [cleaned (str/replace s #"#object\[[^\]]*\]" "nil")]
            (edn/read-string cleaned))
          (catch Exception _ nil))))))

;; ---------------------------------------------------------------------------
;; Plain-text formatters (for CSV / PDF export)
;; ---------------------------------------------------------------------------

(defn- format-data-create-text
  [data]
  (let [pairs (clean-data-pairs data)]
    (if (seq pairs)
      (str/join "\n"
                (map (fn [[k v]]
                       (str (format-label k) ": " (display-value v)))
                     pairs))
      "(sin datos)")))

(defn- format-data-update-text
  [new-data old-data]
  (let [pairs (clean-data-pairs new-data)
        old-map (when (map? old-data) old-data)
        changed (remove (fn [[k v]]
                          (let [old-val (get old-map k)]
                            (or (nil? old-val)
                                (and (instance? java.io.File old-val) true)
                                (= (str old-val) (str v)))))
                        pairs)]
    (if (seq changed)
      (str/join "\n"
                (map (fn [[k v]]
                       (let [label (format-label k)
                             old-val (get old-map k)
                             old-str (if (skip-value? old-val) "(vacio)" (display-value old-val))]
                         (str label ": " old-str " \u2192 " (display-value v))))
                     changed))
      (format-data-create-text new-data))))

(defn- format-data-text
  [raw-data]
  (if-let [data (parse-audit-data raw-data)]
    (if (and (map? data) (contains? data :new))
      (format-data-update-text (:new data) (:old data))
      (format-data-create-text data))
    (or raw-data "")))

;; ---------------------------------------------------------------------------
;; Hiccup HTML formatters (for web / print view)
;; ---------------------------------------------------------------------------

(defn- format-data-create-html
  [data]
  (let [pairs (clean-data-pairs data)]
    (if (seq pairs)
      (into [:div {:style "line-height:1.7"}]
            (map (fn [[k v]]
                   [:div
                    [:span.fw-semibold.me-1 (format-label k) ":"]
                    (display-value v)])
                 pairs))
      [:span.text-muted "(sin datos)"])))

(defn- format-data-update-html
  [new-data old-data]
  (let [pairs (clean-data-pairs new-data)
        old-map (when (map? old-data) old-data)
        changed (remove (fn [[k v]]
                          (let [old-val (get old-map k)]
                            (or (nil? old-val)
                                (and (instance? java.io.File old-val) true)
                                (= (str old-val) (str v)))))
                        pairs)]
    (if (seq changed)
      (into [:div {:style "line-height:1.7"}]
            (map (fn [[k v]]
                   (let [old-val (get old-map k)
                         old-str (if (skip-value? old-val) "(vacio)" (display-value old-val))]
                     [:div.mb-1
                      [:span.fw-semibold.me-1 (format-label k) ":"]
                      [:span.text-decoration-line-through.text-muted.me-1 old-str]
                      [:span.text-success "\u2192 " (display-value v)]]))
                 changed))
      (format-data-create-html new-data))))

(defn- format-data-html
  [raw-data]
  (if-let [data (parse-audit-data raw-data)]
    (if (and (map? data) (contains? data :new))
      (format-data-update-html (:new data) (:old data))
      (format-data-create-html data))
    [:span.text-muted (or raw-data "")]))

;; ---------------------------------------------------------------------------
;; Cell renderers
;; ---------------------------------------------------------------------------

(defn- data-cell-fn
  [row]
  (format-data-html (:data row)))

;; ---------------------------------------------------------------------------
;; Row/column formatters
;; ---------------------------------------------------------------------------

(defn- format-timestamp
  [ts]
  (when (and ts (not (str/blank? (str ts))))
    (try
      (let [instant (java.time.Instant/parse ts)
            zdt (java.time.ZonedDateTime/ofInstant instant (java.time.ZoneId/systemDefault))
            formatter (java.time.format.DateTimeFormatter/ofPattern "MMM dd, yyyy hh:mm a")]
        (.format zdt formatter))
      (catch Exception _ (str ts)))))

(defn- format-operation
  [op]
  (case op
    "create"  "Crear"
    "update"  "Actualizar"
    "delete"  "Eliminar"
    (str/capitalize (name op))))

(defn- format-entity
  [e]
  (when e
    (->> (str/split (name e) #"_")
         (map str/capitalize)
         (str/join " "))))

(defn- format-audit-row
  [row]
  (let [raw-data (:data row)]
    (-> row
        (assoc :data raw-data)
        (assoc :data_text (format-data-text raw-data))
        (assoc :operation (format-operation (:operation row)))
        (assoc :timestamp (format-timestamp (:timestamp row)))
        (assoc :entity (format-entity (:entity row))))))

(defn audit-log
  [request title rows]
  (let [rows (mapv format-audit-row rows)]
    (build-report request title rows "audit-log-report" audit-log-fields
                  {:cell-fn {:data_text data-cell-fn}})))

;; ---------------------------------------------------------------------------
;; Reportes de inmobiliaria — formato de filas
;; ---------------------------------------------------------------------------

(defn- money
  "3250000.0 -> \"$3,250,000\"; 14500.5 -> \"$14,500.50\"."
  [n]
  (if (number? n)
    (let [d (double n)]
      (str "$" (if (== d (Math/round d))
                 (format "%,.0f" d)
                 (format "%,.2f" d))))
    ""))

(defn- full-name
  [nombre apellidos]
  (str/trim (str nombre " " (or apellidos ""))))

(defn- as-text
  [v]
  (if (str/blank? (str v)) "" (str v)))

(defn- as-title
  "Pendiente -> \"Pendiente\"; nil -> \"\"."
  [v]
  (if (str/blank? (str v)) "" (str/capitalize (str v))))

(defn- date-only
  "2026-12-17 14:20:00 -> 2026-12-17 (mejor orden alfabético y en CSV)."
  [v]
  (if (str/blank? (str v)) "" (first (str/split (str v) #"\s+"))))

(defn- ubicacion
  "Colonia, Ciudad (C.P. 21220)."
  [r]
  (let [base (str/join ", " (remove str/blank? [(:colonia r) (:ciudad r)]))
        cp (:codigo_postal r)]
    (cond
      (str/blank? base) (if (str/blank? (str cp)) "" (str "C.P. " cp))
      (str/blank? (str cp)) base
      :else (str base " (C.P. " cp ")"))))

(defn- format-propiedad [r]
  (assoc r
         :tipo (as-title (:tipo r))
         :operacion (as-title (:operacion r))
         :precio_text (money (:precio r))
         :estatus (as-title (:estatus r))
         :ubicacion (ubicacion r)
         :agente (as-text (:agente_nombre r))
         :fecha_publicacion (date-only (:fecha_publicacion r))))

(defn- format-cliente [r]
  (assoc r
         :cliente (full-name (:nombre r) (:apellidos r))
         :tipo (as-title (:tipo r))
         :telefono (as-text (:telefono r))
         :fecha_registro (date-only (:fecha_registro r))
         :activo (if (= "T" (str (:activo r))) "Activo" "Inactivo")))

(defn- format-cita [r]
  (assoc r
         :fecha (date-only (:fecha r))
         :hora (as-text (:hora r))
         :propiedad (as-text (:propiedad r))
         :agente (as-text (:agente r))
         :estatus (as-title (:estatus r))
         :notas (as-text (:notas r))))

(defn- format-oferta [r]
  (assoc r
         :fecha_oferta (date-only (:fecha_oferta r))
         :cliente (as-text (:cliente r))
         :propiedad (as-text (:propiedad r))
         :operacion (as-title (:operacion r))
         :monto_text (money (:monto r))
         :estatus (as-title (:estatus r))
         :notas (as-text (:notas r))))

(defn- format-contrato [r]
  (assoc r
         :tipo (as-title (:tipo r))
         :fecha_inicio (date-only (:fecha_inicio r))
         :fecha_fin (date-only (:fecha_fin r))
         :cliente (as-text (:cliente r))
         :propiedad (as-text (:propiedad r))
         :monto_text (money (:monto r))
         :deposito_text (if (number? (:deposito r)) (money (:deposito r)) "")
         :estatus (as-title (:estatus r))))

(defn- format-pago [r]
  (assoc r
         :fecha (date-only (:fecha r))
         :fecha_pago (date-only (:fecha_pago r))
         :concepto (as-title (:concepto r))
         :monto_text (money (:monto r))
         :estatus (as-title (:estatus r))
         :contrato (as-text (:contrato r))
         :referencia (as-text (:referencia r))))

;; ---------------------------------------------------------------------------
;; Reportes de inmobiliaria — columnas y render
;; ---------------------------------------------------------------------------

(def ^:private propiedades-fields
  (array-map
   :titulo "Título"
   :tipo "Tipo"
   :operacion "Operación"
   :precio_text "Precio"
   :estatus "Estatus"
   :ubicacion "Ubicación"
   :agente "Agente"
   :fecha_publicacion "Publicación"))

(def ^:private clientes-fields
  (array-map
   :cliente "Cliente"
   :rfc "RFC"
   :curp "CURP"
   :tipo "Tipo"
   :telefono "Teléfono"
   :email "Email"
   :fecha_registro "Registro"
   :activo "Activo"))

(def ^:private citas-fields
  (array-map
   :fecha "Fecha"
   :hora "Hora"
   :cliente "Cliente"
   :propiedad "Propiedad"
   :agente "Agente"
   :estatus "Estatus"
   :notas "Notas"))

(def ^:private ofertas-fields
  (array-map
   :fecha_oferta "Fecha"
   :cliente "Cliente"
   :propiedad "Propiedad"
   :operacion "Operación"
   :monto_text "Monto"
   :estatus "Estatus"
   :notas "Notas"))

(def ^:private contratos-fields
  (array-map
   :tipo "Tipo"
   :fecha_inicio "Inicio"
   :fecha_fin "Fin"
   :cliente "Cliente"
   :propiedad "Propiedad"
   :monto_text "Monto"
   :deposito_text "Depósito"
   :estatus "Estatus"))

(def ^:private pagos-fields
  (array-map
   :fecha "Vence"
   :concepto "Concepto"
   :monto_text "Monto"
   :estatus "Estatus"
   :contrato "Contrato"
   :fecha_pago "Pagado"
   :referencia "Referencia"))

(defn propiedades
  [request title rows]
  (build-report request title (mapv format-propiedad rows) "propiedades-report"
                propiedades-fields
                {:cell-fn {:estatus (badges/estatus-cell-fn :estatus)}}))

(defn clientes
  [request title rows]
  (build-report request title (mapv format-cliente rows) "clientes-report"
                clientes-fields))

(defn citas
  [request title rows]
  (build-report request title (mapv format-cita rows) "citas-report"
                citas-fields
                {:cell-fn {:estatus (badges/estatus-cell-fn :estatus)}}))

(defn ofertas
  [request title rows]
  (build-report request title (mapv format-oferta rows) "ofertas-report"
                ofertas-fields
                {:cell-fn {:estatus (badges/estatus-cell-fn :estatus)}}))

(defn contratos
  [request title rows]
  (build-report request title (mapv format-contrato rows) "contratos-report"
                contratos-fields
                {:cell-fn {:estatus (badges/estatus-cell-fn :estatus)}}))

(defn pagos
  [request title rows]
  (build-report request title (mapv format-pago rows) "pagos-report"
                pagos-fields
                {:cell-fn {:estatus (badges/estatus-cell-fn :estatus)}}))
