(ns re.handlers.panel.model
  "Consultas y movimientos del panel de la inmobiliaria.

   Concentra lo que el agente hace en el día a día — registrar a un posible
   cliente, agendar una visita, recibir una oferta y mover sus estatus — para
   no tener que saltar entre los grids de /admin."
  (:require
   [re.models.crud :as crud :refer [Query]]))

(defn- today
  []
  (str (java.time.LocalDate/now)))

(defn- today-plus
  "Fecha ISO (yyyy-MM-dd) `days` días a partir de hoy."
  [days]
  (str (.plusDays (java.time.LocalDate/now) (long days))))

(defn- count1
  [sql]
  (or (:count (first (Query sql))) 0))

;; ---------------------------------------------------------------------------
;; Lecturas
;; ---------------------------------------------------------------------------

(defn kpis
  "Contadores del encabezado del panel."
  []
  (let [hoy (today)
        mes (str (subs hoy 0 8) "01")]
    {:propiedades (count1 "select count(*) as count from propiedades where estatus in ('disponible','reservado')")
     :citas-hoy   (count1 ["select count(*) as count from citas where fecha = ? and estatus in ('programada','confirmada')" hoy])
     :ofertas     (count1 "select count(*) as count from ofertas where estatus = 'pendiente'")
     :clientes    (count1 ["select count(*) as count from clientes where fecha_registro >= ?" mes])
     :contratos   (count1 "select count(*) as count from contratos where estatus = 'activo'")
     :por-cobrar  (count1 "select count(*) as count from pagos where estatus in ('pendiente','vencido')")}))

(defn agenda
  "Citas pendientes (programadas o confirmadas) hasta 7 días hacia adelante.
   Incluye las atrasadas, que el panel marca en rojo."
  []
  (Query ["select c.id, c.fecha, c.hora, c.estatus, c.notas,
                  cl.nombre as cliente_nombre, cl.apellidos as cliente_apellidos,
                  p.titulo as propiedad, p.operacion
           from citas c
           join clientes cl on cl.id = c.cliente_id
           left join propiedades p on p.id = c.propiedad_id
           where c.estatus in ('programada','confirmada')
             and c.fecha <= ?
           order by c.fecha, c.hora
           limit 15"
          (today-plus 7)]))

(defn ofertas
  "Ofertas que todavía no se han decidido."
  []
  (Query "select o.id, o.monto, o.moneda, o.fecha_oferta, o.notas,
                  cl.nombre as cliente_nombre, cl.apellidos as cliente_apellidos,
                  p.titulo as propiedad, p.operacion
           from ofertas o
           join clientes cl on cl.id = o.cliente_id
           join propiedades p on p.id = o.propiedad_id
           where o.estatus = 'pendiente'
           order by o.fecha_oferta desc
           limit 8"))

(defn propiedades
  "Inmuebles que se pueden mostrar o cerrar (disponibles y reservados)."
  []
  (Query "select p.id, p.titulo, p.tipo, p.operacion, p.precio, p.estatus,
                  p.colonia, p.codigo_postal, p.recamaras, p.banos,
                  p.metros_construccion, a.nombre as agente
           from propiedades p
           left join agentes a on a.id = p.agente_id
           where p.estatus in ('disponible','reservado')
           order by p.fecha_publicacion desc, p.id desc
           limit 9"))

(defn clientes-opts
  []
  (Query "select id, nombre, apellidos from clientes where activo = 'T' order by nombre, apellidos"))

(defn propiedades-opts
  []
  (Query "select id, titulo, operacion, precio from propiedades where estatus in ('disponible','reservado') order by titulo"))

(defn dashboard-data
  []
  {:kpis (kpis)
   :agenda (agenda)
   :ofertas (ofertas)
   :propiedades (propiedades)
   :clientes (clientes-opts)
   :propiedades-opts (propiedades-opts)})

;; ---------------------------------------------------------------------------
;; Movimientos
;; ---------------------------------------------------------------------------

(defn crear-cliente!
  [params]
  (crud/process-regular-form params "clientes"))

(defn crear-cita!
  [params]
  (crud/process-regular-form params "citas"))

(defn crear-oferta!
  [params]
  (crud/process-regular-form params "ofertas"))

(defn actualizar-cita!
  [id estatus]
  (crud/Save "citas" {:id id :estatus estatus} ["id = ?" id]))

(defn actualizar-oferta!
  [id estatus]
  (crud/Save "ofertas" {:id id :estatus estatus} ["id = ?" id]))
