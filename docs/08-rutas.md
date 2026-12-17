# 08 — Rutas HTTP

> **Fuente canónica:** `src/re/core.clj` (`app-routes`), `src/re/engine/router.clj`, `src/re/routes/{routes,proutes,fk_api,tabgrid,i18n}.clj`.

## 1. Orden de apilado (importante)

En `app-routes` el orden es **específico primero, genérico después**:

```clojure
(route/resources "/")                                    ; assets estáticos
(route/files (:path config) {:root (:uploads config)})   ; uploads
open-routes                                              ; públicas
i18n-routes                                              ; cambio de idioma
password-routes  (wrap-login)                            ; cambio/temp password
fk-api-routes    (wrap-login)                            ; API FK
tabgrid-routes   (wrap-login)                            ; API tabgrid
proutes          (wrap-login)                            ; — ruta legacy —
(engine/get-routes) (wrap-login)                         ; motor /admin/:entity (actual)
(route/not-found "Not Found")
```

## 2. Rutas públicas (`open-routes`)

| Ruta | Método | Handler | Descripción |
|------|--------|---------|-------------|
| `/` | GET | `home/main` | Home |
| `/home/login` | GET | `home/login` | Formulario de login |
| `/home/login` | POST | `home/login-user` | Autenticación |
| `/home/logoff` | GET | `home/logoff-user` | Cerrar sesión |
| `/home/forgot-password` | GET | `home/forgot-password` | Formulario de recuperación |
| `/home/forgot-password` | POST | `home/process-forgot-password` | Enviar correo con temp password |

## 3. Rutas protegidas de sesión

### Password (`password-routes`)

| Ruta | Método | Descripción |
|------|--------|-------------|
| `/change/password` | GET/POST | Cambiar contraseña |
| `/home/temp-password` | GET/POST | Usar/temporal del correo |

### Panel, dashboard y reportes (`proutes`)

| Ruta | Método | Descripción |
|------|--------|-------------|
| `/dashboard` | GET | Dashboard genérico (conteo por tabla) |
| `/panel` | GET | **Panel de la inmobiliaria** — ver [09-dashboard-reportes.md](09-dashboard-reportes.md) |
| `/panel/cliente` | POST | Registrar un posible cliente |
| `/panel/cita` | POST | Agendar una cita/visita |
| `/panel/oferta` | POST | Registrar una oferta |
| `/panel/cita-estado` | POST | Mover estatus de una cita |
| `/panel/oferta-estado` | POST | Mover estatus de una oferta |
| `/reports/users` | GET | Reporte de usuarios |
| `/reports/audit-log` | GET | Bitácora |

### Motor (`engine-routes` bajo `/admin/:entity`)

| Ruta | Descripción |
|------|-------------|
| `GET /admin/:entity/` | Grilla (listado) — usa TabGrid |
| `GET /admin/:entity/add-form` | Formulario de nuevo |
| `GET /admin/:entity/add-form/:parent_id` | Nuevo con padre (subgrid) |
| `GET /admin/:entity/edit-form/:id` | Formulario de edición |
| `POST /admin/:entity/save` | Guardar (crear/editar) |
| `POST /admin/:entity/delete/:id` | Borrar |
| `GET /admin/:entity/delete/:id` | Borrar (ruta legacy, retenida) |
| `GET /admin/:entity/subgrid` | Subgrid embebido |
| `GET /admin/:entity/:id` | Detalle de un registro |
| `GET /dashboard/:entity` | Dashboard de entidad |
| `GET /admin/reload-config` | Recargar config en caliente (sin auth de rol; admon) |

La **pertenencia de entidad** (`get-entity-from-request`) valida que la entidad exista; `check-permission` usa `:rights` de la entidad contra el nivel del usuario.

### TabGrid AJAX (`tabgrid.clj`)

| Ruta | Descripción |
|------|-------------|
| `GET /tabgrid/load-subgrid` | Fila de subgrid |
| `GET /tabgrid/get-parent` | Datos del padre |
| `POST /tabgrid/dissociate` | Desvincular N:M |
| `GET /tabgrid/pivot-form` | Formulario de fila pivote |
| `GET /tabgrid/m2m-pane` / `subgrid-pane` | Paneles |
| `POST /tabgrid/save-pivot` | Guardar pivote |
| `GET /tabgrid/link-form` + `POST /tabgrid/link-save` | Enlazar 1:1 |

### API FK (`fk_api.clj`) — ver [04-campos-fk.md](04-campos-fk.md)

| Ruta | Método | Descripción |
|------|--------|-------------|
| `/api/fk-options` | GET | Opciones del select FK |
| `/api/fk-create` | POST | Crear registro desde modal "+" |
| `/api/fk-modal-config` | GET | Config+HTML del modal de creación |

### i18n (`i18n.clj`)

`GET /set-language/<locale>` — cambia idioma (es/en) y guarda en sesión.

## 4. Controladores (MVC de páginas custom)

Las páginas que no son CRUD (dashboards, reportes, login, impresión) siguen el patrón **MVC**:

| Def | Qué es |
|-----|--------|
| `src/<app>/handlers/<nombre>/controller.clj` | Controlador: `(defn main [params])` → respuesta Ring (no existe ningún `controllers/`) |
| `src/<app>/models/` | Acceso a datos (framework) |
| `src/<app>/handlers/<nombre>/view.clj` | HTML/Hiccup de la página |
| `src/<app>/handlers/<nombre>/model.clj` | Datos de la página |

`proutes` mantiene **compatibilidad con las rutas legacy** (las que genera el scaffold antiguo). Para una página nueva: `lein gen-handler <nombre>` crea controller+model+view en `src/re/handlers/<nombre>/` y añade **solo el `:require`** a `proutes.clj` — **tú escribes las rutas** (`GET/POST` en `defroutes proutes`); nada se registra automáticamente. También desde el producto: `java -jar re.jar --gen-handler <nombre> --path <proyecto>` (Menú opción 15); paso a paso en [25-tutorial-handler-manual.md](../../docs/25-tutorial-handler-manual.md).

## 5. Respuestas y seguridad de rutas

- `wrap-login` redirige a `home/login` si no hay `:user_id` en sesión.
- `wrap-security-headers` (outermost) añade: CSP, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` (anula el `SAMEORIGIN` de ring-defaults), `Referrer-Policy: same-origin`. Seguridad detallada en [10-seguridad.md](10-seguridad.md).
- Middleware global: `wrap-defaults site-defaults` con anti-forgery CSRF activo y cookie-store `LS`, sesión 8 h.