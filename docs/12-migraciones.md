# 12 — Migraciones y base de datos

> **Fuente canónica:** `src/re/migrations.clj`, `src/re/models/cdb.clj`, `src/re/db/{setup,converter,migrator}.clj`, `resources/config/app-config.edn`, `project.clj`.

## 1. Convención de archivos

```
resources/migrations/
├── 001-users.sqlite.up.sql        ← migración: número + nombre + motor + up/down
├── 001-users.sqlite.down.sql
├── 002-users_view.sqlite.up.sql
├── 101-productos.sqlite.up.sql
└── ...
```

**Regla del nombre**: `NNN-<nombre>.<motor>.{up|down}.sql`

- `NNN` = número de orden (puede dejar huecos: 001, 002, 006...).
- `<motor>` = `sqlite`, `mysql`, `postgresql` (puedes tener el mismo número para varios motores).
- `up.sql` aplica, `down.sql` revierte.

Los editores de migración (BD) se leen del config `:connections`.

## 2. Comandos

| Comando | Qué hace |
|---------|----------|
| `lein migrate` | Aplica las migraciones pendientes en orden |
| `lein rollback` | Revierte la última migración aplicada |
| `lein database [localdb\|pg\|mysql]` | Siembra los **usuarios del sistema** en la BD indicada (default `mysql`; `pg`/`:pg` = postgres, `localdb` = sqlite) |
| `lein seed-non-users [localdb]` | Siembra el **demo** (todo menos usuarios) |
| `lein seed-realstate [localdb]` | Siembra el **demo de inmobiliaria** (Mexicali, B.C.; fechas relativas a hoy) |
| `lein setup-demo` | Todo en un JVM: migrate + usuarios + demo |
| `lein setup-ai-db` | Todo en un JVM: migrate + usuarios (proyectos IA) |
| `lein convert-migrations [mysql\|postgresql]` | Convierte las migraciones SQLite para otro motor |
| `lein copy-data <origen> <destino> [--clear]` | Copia datos entre BDs |
| `lein fw-upgrade` | Actualiza el framework del proyecto |
| `lein setup` | Setup de proyecto (dependencias + configuración) |

Ejemplos de copy-data:

```bash
lein copy-data localdb mysql            # SQLite → MySQL
lein copy-data mysql localdb            # MySQL → SQLite
lein copy-data localdb postgresql       # SQLite → PostgreSQL
lein copy-data mysql --clear            # MySQL → SQLite limpiando destino
```

## 3. Conexiones de BD

Se definen en `resources/config/app-config.edn`:

```clojure
;; resources/config/app-config.edn — sección TOP-LEVEL :connections
:connections {:sqlite   {:db-type   "sqlite"
                         :db-class  "org.sqlite.JDBC"
                         :db-name   "db/mitienda"}
              :postgres {:db-type   "postgresql"
                         :db-class  "org.postgresql.Driver"
                         :db-name   "//localhost:5432/mitienda"
                         :db-user   "postgres"
                         :db-pwd    "..."}
              :main     :sqlite      ; alias: la que usa `lein migrate`
              :default  :sqlite      ; alias: la que usa la aplicación
              :pg       :postgres}   ; alias: una entidad la referencia con :connection :pg
```

- Las claves son `:db-type`, `:db-class`, `:db-name`, `:db-user`, `:db-pwd` (no existen `:kind`, `:name`, `:host`, `:port`, `:db`, `:user`, `:password` ni `:default-connection`); los alias (`:default`, `:main`, `:pg`…) apuntan a una conexión real.
- Una entidad elige conexión con `:connection :pg` (default `:default`); las migraciones usan `:main`.
- Drivers activos: MySQL, PostgreSQL, SQLite (SQL Server/H2/Oracle opcionales, descomentar en `project.clj`).

## 4. Auditoría del sistema

- La tabla `users` y `audit_log` son parte del framework (migraciones `001-` y `006-`).
- `setup-demo`/`setup-ai-db` las crean + siembran sin pasos manuales.

## 5. Errores típicos

| Error | Causa probable |
|-------|----------------|
| `SQLITE_CANTOPEN` | Falta el archivo `/db/<nombre>.sqlite`; corre `lein migrate` primero (la suite completa requiere el `db/` del framework). |
| La migración falla con constraint | Otra migración ya creó la tabla; renombra con número posterior. |
| `copy-data` a MySQL falla | Conexión `:pg`/mysql sin credenciales en `app-config.edn`. |