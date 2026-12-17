# 13 — Comandos del proyecto y variables de entorno

> **Fuente canónica:** `project.clj` (aliases), `src/re/engine/scaffold.clj` (parse-args), `src/re/config/loader.clj` (env), `src/cgen_ai/*` (producto).

## 1. Aliases del proyecto generado (`lein <alias>`)

Definidos en `project.clj` de cada proyecto:

| Alias | Main | Descripción |
|-------|------|-------------|
| `migrate` | `re.migrations/migrate` | Aplica migraciones pendientes |
| `rollback` | `re.migrations/rollback` | Revierte la última migración |
| `database [localdb\|pg\|:pg\|mysql]` | `re.models.cdb/database` | Siembra usuarios del sistema (default: mysql) |
| `seed-non-users [localdb\|pg]` | `re.models.cdb/seed-non-users` | Siembra todo menos usuarios (demo) |
| `seed-realstate [localdb\|pg]` | `re.models.cdb/seed-realstate` | Siembra el demo de inmobiliaria: agentes, clientes, propiedades, imágenes, citas, ofertas, contratos y pagos en Mexicali, B.C., con fechas relativas a hoy (no toca `estados` ni `users`) |
| `setup-demo` | `re.db.setup` | migrate + usuarios + demo en un JVM |
| `setup-ai-db` | `re.db.setup-ai` | migrate + usuarios (proyectos IA) |
| `scaffold [..]` | `re.engine.scaffold` | Genera entidades desde la BD (ver [14-scaffold.md](14-scaffold.md)) |
| `convert-migrations [mysql\|postgresql]` | `re.db.converter` | Convierte migraciones SQLite para otro motor |
| `copy-data <origen> <destino> [--clear]` | `re.db.migrator` | Copia datos entre BDs |
| `gen-handler <nombre> [remove]` | `re.gen.handler` | Genera/elimina esqueleto MVC en `handlers/<nombre>/` y añade/solo el `:require` en `proutes.clj` — **las rutas las escribes tú** (no se registra ninguna automáticamente) |
| `i18n-lint [dir]` | `re.i18n.lint` | Valida claves de traducción |
| `clean-demo` | `re.tools.clean-demo` | Elimina entidades/handlers de ejemplo |
| `fw-upgrade` | `re.tools.upgrade` | Actualiza el framework del proyecto |
| `task <nombre> [args...]` | `re.tasks/-main` | Ejecuta una tarea programada (batch/cron) de `src/<proyecto>/tasks/<nombre>.clj` |
| `setup` | `re.tools.setup` | Setup de entorno |

Más runtime:
- `lein with-profile dev run` — servidor de desarrollo (recarga config).
- `lein uberjar` — build de producción (`target/uberjar/re.jar`).
- `lein repl` — REPL.
- Tareas programadas (batch, sin servidor): `java -jar <proyecto>.jar --task <nombre>` ejecuta una tarea y `java -jar <proyecto>.jar --task --list` lista las disponibles. En desarrollo, `lein task <nombre>` equivale. Ver [`24-tutorial-nl-tasks.md`](../../docs/24-tutorial-nl-tasks.md).
- Handlers manuales (`gen-handler`) también desde el producto: `java -jar re.jar --gen-handler <nombre> --path <proyecto>` crea el esqueleto y `--remove-handler <nombre>` lo elimina (o Menú opción 15). Ver [`25-tutorial-handler-manual.md`](../../docs/25-tutorial-handler-manual.md).

## 2. Flags del scaffold (resumen)

```bash
lein scaffold <tabla> [<t2> <t3>]    --force --no-hooks --ai --conn <key>
   --rights [U A S] --title "..."    --offline --interactive --model <model>
lein scaffold --all [--exclude a,b,c]
lein scaffold --stats
```

| Flag | Descripción |
|------|-------------|
| `<tablas>...` | Tablas a scafollear (varias en un JVM) |
| `--all` | Todas las tablas no-sistema |
| `--exclude a,b,c` | Excluir tablas (con `--all`) |
| `--force` | Sobrescribir configs existentes |
| `--no-hooks` | Saltar generación de stubs de hooks |
| `--offline` | Usar DDL de `resources/migrations/` en vez de BD en vivo |
| `--conn <key>` | Conexión (`:default`, `:pg`, `:localdb`) |
| `--rights [U A S]` | Niveles (default `["U" "A" "S"]`) |
| `--title "..."` | Título custom |
| `--ai` | Hooks asistidos por Ollama (propone, confirma, aprende) |
| `--interactive` | Preguntar antes de sobrescribir (con `--force`) |
| `--model <name>` | Modelo Ollama (default `qwen2.5-coder:7b`) |
| `--stats` | Métricas del aprendizaje IA del scaffold |

## 3. Variables de entorno

### Producto CGEN AI (`re.jar`)

| Variable | Efecto |
|----------|--------|
| `CGEN_USE_JAR` | `1` → `re.sh` usa el jar en vez de `lein run` |
| `CGEN_CACHE_DIR` | Dónde se guarda Leiningen/caché (default `~/.cache/re-ai/`) |
| `CGEN_NO_MODELS=1` | Saltar descarga de modelos — el valor debe ser **exactamente `1`** (también existe el flag `--no-models`) |
| `CGEN_RAG` (`0`) | Desactivar RAG (igual que `--no-rag`) |
| `CGEN_WORK_DIR` | Directorio de trabajo donde se extrae el framework del jar |
| `OLLAMA_BIN` | Binario portable de Ollama a embeber en `build-jar.sh` |
| `OLLAMA_PLATFORM` | Forzar plataforma de Ollama embebido (ej. `linux-amd64`) |
| `CGEN_EMBED_OLLAMA=0` | No embeber Ollama en el jar |
| `OLLAMA_HOST` | **No la lee ningún código Clojure** (0 `getenv`); los scripts `create-project.sh`/`create-dashboard.sh` la asignan ellos mismos (`OLLAMA_HOST="127.0.0.1:11434"`, sin `http://`), sobrescribiendo cualquier valor del entorno |
| `CGEN_OLLAMA_VERSION` | Versión del Ollama portable a descargar |
| `CGEN_OLLAMA_URL` | URL del binario portable (ajustes/offline) |
| `CGEN_OLLAMA_SHA256` | Hash SHA-256 esperado del binario (verificación) |
| `CGEN_OLLAMA_DIR` | Directorio donde se instala el portátil de Ollama |

### Framework (proyecto generado)

| Variable | Efecto |
|----------|--------|
| `CGEN_SESSION_SECRET` | Secreto de sesión (ver [10-seguridad.md](10-seguridad.md)) |

## 4. Config de la app (`resources/config/app-config.edn`)

Claves verificadas (sección por sección):

| Sección | Claves | Notas |
|---------|--------|-------|
| `:app` | `:session-timeout 28800` · `:default-locale :es` · `:cookie-name "LS"` · `:max-file-size-mb 5` · `:grid-display-limit 7` · `:max-field-description-length 100` · `:pagination-size 25` | **Sí se leen**: `:max-file-size-mb` (`crud.clj`) y `:pagination-size` (`loader.clj`). **Sin efecto** (hardcodeados en código): `:session-timeout` y `:cookie-name` (`core.clj`: 28800 / `"LS"`), `:default-locale` (`i18n/core.clj`: `:es`), `:grid-display-limit` (`config.clj`: `take 7`), `:max-field-description-length` (0 lecturas). |
| `:database` | `:error-codes {postgres mysql sqlite}` (unique/fk/not-null/check/too-long) · `:connection-params {mysql postgres sqlite}` | Ver [10-seguridad.md](10-seguridad.md) y [12-migraciones.md](12-migraciones.md) |
| `:ui` | `:themes [lista de temas Bootswatch]` · `:default-theme "sandstone"` · `:assets {:base-path "/assets" :logo ... :thumbnail-width 42 :thumbnail-height 32}` | **`:themes` y `:default-theme` no se leen**: el switcher itera `theme-options` hardcodeado en `layout.clj` y el fallback del JS es `'sketchy'`. `:assets` sí se usa (`[:ui :assets :thumbnail-width]`). |
| `:security` | `:csrf-token-name "anti-forgery-token"` · `:ajax-header "x-requested-with"` · `:session-secret-key` · `:allowed-file-types` · `:max-login-attempts 5` · `:lockout-duration 900` | Ver [10-seguridad.md](10-seguridad.md) |
| `:routes` | `:login "/home/login"` · `:logout "/home/logoff"` · `:password-change "/change/password"` · `:admin-prefix "/admin"` · `:api-prefix "/api"` · `:upload-prefix "/uploads"` | |
| `:roles` | `:hierarchy ["S" "A" "U"]` · `:labels` · `:permissions {:S [:all] :A [:create :read :update :delete] :U [:read]}` | |
| `:connections` | `:mysql :sqlite :postgres` con `:db-type :db-class :db-name :db-user :db-pwd` + alias `:main :default :db :pg :localdb` | default `:sqlite` |
| App | `:uploads` · `:site-name` · `:company-name "change_me"` · `:port 3000` · `:tz "US/Pacific"` · `:base-url` · `:img-url` · `:path "/uploads/"` | |
| Uploads | `:max-upload-mb 5` · `:allowed-image-exts` · `:allowed-upload-exts {:file :pdf :document}` | |
| Email | `:email-host` · `:email-port 465` · `:email-user` · `:email-passwd` · `:email-ssl true` | Plantilla `change_me` |

> Fuente: `resources/config/app-config.edn` (valores reales). Si un valor no aparece en el archivo, el loader aplica el fallback verificado en `config/loader.clj`.