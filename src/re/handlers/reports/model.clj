(ns re.handlers.reports.model
  (:require
   [re.models.crud :refer [Query]]))

(def ^:private users-sql
  "
  select * from users_view
  ")

(defn get-users
  []
  (Query users-sql))

(def ^:private audit-log-sql
  "
  select a.*, coalesce(u.username, 'anonymous') as user_name
  from audit_log a
  left join users u on a.user_id = u.id
  order by a.timestamp desc
  ")

(defn get-audit-log
  []
  (Query audit-log-sql))

;; ---------------------------------------------------------------------------
;; Reportes de inmobiliaria
;; ---------------------------------------------------------------------------

(def ^:private propiedades-sql
  "
  select p.id, p.titulo, p.tipo, p.operacion, p.precio, p.estatus,
         p.colonia, p.ciudad, p.codigo_postal, p.fecha_publicacion,
         a.nombre as agente_nombre
  from propiedades p
  left join agentes a on a.id = p.agente_id
  order by p.id
  ")

(defn get-propiedades
  []
  (Query propiedades-sql))

(def ^:private clientes-sql
  "
  select id, nombre, apellidos, rfc, curp, tipo, email, telefono,
         activo, fecha_registro
  from clientes
  order by nombre, apellidos
  ")

(defn get-clientes
  []
  (Query clientes-sql))

(def ^:private citas-sql
  "
  select c.id, c.fecha, c.hora, c.estatus, c.notas,
         trim(cl.nombre || ' ' || coalesce(cl.apellidos, '')) as cliente,
         p.titulo as propiedad,
         a.nombre as agente
  from citas c
  join clientes cl on cl.id = c.cliente_id
  left join propiedades p on p.id = c.propiedad_id
  left join agentes a on a.id = c.agente_id
  order by c.fecha desc, c.hora, c.id desc
  ")

(defn get-citas
  []
  (Query citas-sql))

(def ^:private ofertas-sql
  "
  select o.id, o.fecha_oferta, o.monto, o.estatus, o.notas, p.operacion,
         trim(cl.nombre || ' ' || coalesce(cl.apellidos, '')) as cliente,
         p.titulo as propiedad
  from ofertas o
  join clientes cl on cl.id = o.cliente_id
  join propiedades p on p.id = o.propiedad_id
  order by o.fecha_oferta desc, o.id desc
  ")

(defn get-ofertas
  []
  (Query ofertas-sql))

(def ^:private contratos-sql
  "
  select ct.id, ct.tipo, ct.monto, ct.deposito, ct.fecha_inicio, ct.fecha_fin,
         ct.estatus,
         trim(cl.nombre || ' ' || coalesce(cl.apellidos, '')) as cliente,
         p.titulo as propiedad
  from contratos ct
  join clientes cl on cl.id = ct.cliente_id
  join propiedades p on p.id = ct.propiedad_id
  order by ct.fecha_inicio desc, ct.id desc
  ")

(defn get-contratos
  []
  (Query contratos-sql))

(def ^:private pagos-sql
  "
  select pa.id, pa.fecha, pa.monto, pa.concepto, pa.estatus, pa.referencia,
         pa.fecha_pago,
         ct.tipo || ' - ' || p.titulo as contrato
  from pagos pa
  join contratos ct on ct.id = pa.contrato_id
  join propiedades p on p.id = ct.propiedad_id
  order by pa.fecha, pa.id
  ")

(defn get-pagos
  []
  (Query pagos-sql))
