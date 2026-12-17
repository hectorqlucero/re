CREATE TABLE IF NOT EXISTS estados (
  -- Entidades federativas de Mexico
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  codigo TEXT UNIQUE,
  nombre TEXT NOT NULL
);

INSERT INTO estados (codigo, nombre) VALUES
  ('AGU', 'Aguascalientes'),
  ('BCN', 'Baja California'),
  ('BCS', 'Baja California Sur'),
  ('CAM', 'Campeche'),
  ('CHP', 'Chiapas'),
  ('CHH', 'Chihuahua'),
  ('CMX', 'Ciudad de Mexico'),
  ('COA', 'Coahuila'),
  ('COL', 'Colima'),
  ('DUR', 'Durango'),
  ('GTO', 'Guanajuato'),
  ('GRO', 'Guerrero'),
  ('HGO', 'Hidalgo'),
  ('JAL', 'Jalisco'),
  ('MEX', 'Estado de Mexico'),
  ('MICH', 'Michoacan'),
  ('MOR', 'Morelos'),
  ('NAY', 'Nayarit'),
  ('NLE', 'Nuevo Leon'),
  ('OAX', 'Oaxaca'),
  ('PUE', 'Puebla'),
  ('QRO', 'Queretaro'),
  ('ROO', 'Quintana Roo'),
  ('SLP', 'San Luis Potosi'),
  ('SIN', 'Sinaloa'),
  ('SON', 'Sonora'),
  ('TAB', 'Tabasco'),
  ('TAM', 'Tamaulipas'),
  ('TLAX', 'Tlaxcala'),
  ('VER', 'Veracruz'),
  ('YUC', 'Yucatan'),
  ('ZAC', 'Zacatecas');

CREATE TABLE IF NOT EXISTS clientes (
  -- Personas que compran, rentan o invierten
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  nombre TEXT NOT NULL,
  apellidos TEXT,
  rfc TEXT UNIQUE,
  curp TEXT UNIQUE,
  email TEXT,
  telefono TEXT,
  celular TEXT,
  -- tipo: comprador, arrendatario, inversionista, proveedor
  tipo TEXT,
  notas TEXT,
  activo TEXT DEFAULT 'T',
  fecha_registro TEXT DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS agentes (
  -- Inmobiliarios que atienden propiedades y clientes
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER REFERENCES users(id) ON DELETE SET NULL,
  nombre TEXT NOT NULL,
  email TEXT,
  telefono TEXT,
  activo TEXT DEFAULT 'T',
  fecha_ingreso TEXT DEFAULT (date('now'))
);

CREATE TABLE IF NOT EXISTS propiedades (
  -- Inmuebles en venta o renta
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  titulo TEXT NOT NULL,
  descripcion TEXT,
  -- tipo: casa, departamento, terreno, local, oficina, bodega
  tipo TEXT,
  -- operacion: venta, renta
  operacion TEXT,
  precio REAL,
  moneda TEXT DEFAULT 'MXN',
  estado_id INTEGER REFERENCES estados(id),
  ciudad TEXT,
  colonia TEXT,
  calle TEXT,
  numero TEXT,
  codigo_postal TEXT,
  lat REAL,
  lng REAL,
  recamaras INTEGER,
  banos INTEGER,
  medio_banos REAL,
  estacionamientos INTEGER,
  metros_construccion REAL,
  metros_terreno REAL,
  antiguedad_anios INTEGER,
  -- estatus: disponible, reservado, vendido, arrendado, baja
  estatus TEXT DEFAULT 'disponible',
  agente_id INTEGER REFERENCES agentes(id) ON DELETE SET NULL,
  fecha_publicacion TEXT,
  fecha_alta TEXT DEFAULT (datetime('now')),
  notas TEXT
);

CREATE TABLE IF NOT EXISTS propiedad_imagenes (
  -- Fotos de cada inmueble
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  propiedad_id INTEGER NOT NULL REFERENCES propiedades(id) ON DELETE CASCADE,
  imagen TEXT NOT NULL,
  descripcion TEXT,
  orden INTEGER DEFAULT 0,
  principal TEXT DEFAULT 'F'
);

CREATE TABLE IF NOT EXISTS citas (
  -- Visitas programadas a las propiedades
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  cliente_id INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
  propiedad_id INTEGER REFERENCES propiedades(id) ON DELETE SET NULL,
  agente_id INTEGER REFERENCES agentes(id) ON DELETE SET NULL,
  fecha TEXT NOT NULL,
  hora TEXT,
  -- estatus: programada, confirmada, realizada, cancelada
  estatus TEXT DEFAULT 'programada',
  notas TEXT,
  fecha_creacion TEXT DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS ofertas (
  -- Ofertas recibidas por los inmuebles
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  propiedad_id INTEGER NOT NULL REFERENCES propiedades(id) ON DELETE CASCADE,
  cliente_id INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
  monto REAL NOT NULL,
  moneda TEXT DEFAULT 'MXN',
  fecha_oferta TEXT DEFAULT (date('now')),
  -- estatus: pendiente, aceptada, rechazada, contrapropuesta
  estatus TEXT DEFAULT 'pendiente',
  notas TEXT
);

CREATE TABLE IF NOT EXISTS contratos (
  -- Contratos de venta o arrendamiento
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  propiedad_id INTEGER NOT NULL REFERENCES propiedades(id),
  cliente_id INTEGER NOT NULL REFERENCES clientes(id) ON DELETE CASCADE,
  agente_id INTEGER REFERENCES agentes(id) ON DELETE SET NULL,
  -- tipo: venta, renta
  tipo TEXT NOT NULL,
  monto REAL NOT NULL,
  moneda TEXT DEFAULT 'MXN',
  fecha_inicio TEXT,
  fecha_fin TEXT,
  deposito REAL,
  -- estatus: borrador, activo, finalizado, cancelado
  estatus TEXT DEFAULT 'borrador',
  notas TEXT,
  fecha_creacion TEXT DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS pagos (
  -- Pagos de rentas, depositos y comisiones
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  contrato_id INTEGER NOT NULL REFERENCES contratos(id) ON DELETE CASCADE,
  fecha TEXT,
  monto REAL NOT NULL,
  -- concepto: renta, mantenimiento, deposito, venta, comision
  concepto TEXT,
  -- estatus: pendiente, pagado, vencido
  estatus TEXT DEFAULT 'pendiente',
  referencia TEXT,
  notas TEXT,
  fecha_pago TEXT
);
