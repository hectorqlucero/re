# 10 — Seguridad

> **Fuente canónica:** `src/re/config/loader.clj` (config + mensajes vía i18n), `src/re/core.clj` (middleware, cabeceras, errores), `src/re/handlers/home/{controller,model}.clj` (login), `resources/i18n/es.edn` (mensajes de error).

## 1. Autenticación

- **Login**: POST `/home/login` valida `username` (acepta el email) contra la tabla `users`.
- **Password**: con `buddy/buddy-hashers` (bcrypt/argon2). Los usuarios sembrados: `admin@example.com` → `admin` (o `CGEN_ADMIN_PASSWORD`), `user@example.com` → `user`, `system@example.com` → `system`.
- **Sesión**: cookie firmada `LS` (8 horas — `28800` y el nombre están **hardcodeados** en `core.clj`; la clave `:app :session-timeout` no se lee), cookie-store.
- **Intento de login por fuerza bruta**: `:security :max-login-attempts` (default `5`) y `:lockout-duration` segundos (default `900` = 15 min). Validación solo con `hashers/check` (buddy): **no** existe detección de passwords legacy md5.

## 2. Secreto de sesión (crítico)

Orden de precedencia:

1. Variable de entorno **`CGEN_SESSION_SECRET`** (recomendado).
2. `:security :session-secret-key` en `config/app-config.edn` / `private/config.clj` / `private/config.edn`.
3. Si no hay (o es el default público `rs-session-key`): se usa un **secreto aleatorio efímero** y se imprime un `[WARN]` — las sesiones se invalidan al reiniciar.

> **Nunca** uses `rs-session-key` en producción: es público (aparece como fallback en código). Define `CGEN_SESSION_SECRET` aunque el framework no imprima warning (por diseño, solo advierte si el valor es el default o está vacío).

## 3. Rol / niveles (jerarquía)

```clojure
:roles {:hierarchy ["S" "A" "U"]   ; System > Admin > User
        :labels {"S" "System" "A" "Administrator" "U" "User"}}
```

| Nivel | Alcance |
|-------|---------|
| `S` (System) | Todo |
| `A` (Admin) | Todo menos nada especial de S |
| `U` (User) | Lo que le permitan los `:rights` de cada entidad |

- `:rights` de cada entidad define qué niveles ven/acceden a esa entidad (default `["U" "A" "S"]`).
- `has-permission?` + `check-permission` en el router: **entidad denegada → 200 con pantalla "Access Denied"** (no 403) basada en `:rights`.
- `user-level` determina el menú: usuarios (U/A/S), público o ninguno.

## 4. Cabeceras de seguridad

Las añade `wrap-security-headers` (outermost):

| Cabecera | Valor |
|----------|-------|
| `Content-Security-Policy` | `default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'` |
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` (más estricto que el `SAMEORIGIN` de ring-defaults) |
| `Referrer-Policy` | `same-origin` |

## 5. CSRF

- `wrap-defaults` con `:security :anti-forgery true` y token `anti-forgery-token`.
- El login del menú y los formularios `POST` envían el token; cualquier falta de token CSRF → `403` con mensaje i18n (`get-error-message :security :csrf` → clave real `:db/security-csrf` en `resources/i18n/es.edn`).
- Header AJAX: `x-requested-with` (`:security :ajax-header`).

## 6. Errores SQL amigables (maps a códigos HTTP)

`wrap-exception-handling` (`core.clj`) clasifica los errores de BD con `classify-sql`, usando `:database :error-codes` del app-config (defaults en `loader.clj`) — `crud` no participa en la clasificación:

| Error | HTTP | Condición |
|-------|------|-----------|
| `:unique` | `409` | Violación de constraint único (código SQL por motor: `23505` PG, `1062` MySQL, `UNIQUE constraint failed` SQLite) |
| `:fk` | `409` | Violación de clave foránea (FK constraint failed) |
| `:not-null` | `422` | Campo requerido ausente (NOT NULL) |
| `:check` | `422` | Violación de constraint check |
| `:too-long` | `422` | Valor demasiado largo |
| otro | `400` | Genérico |

Los mensajes salen de i18n — `get-error-message` arma la clave `:db/database-<tipo>` y la resuelve en `resources/i18n/es.edn`/`en.edn` según locale. (`resources/config/messages.edn` se carga pero **nadie lo lee**.)

## 7. Audit (sendas)

- No es un flag: el motor detecta tablas con columnas `created_by, created_at, modified_by, modified_at` y escribe en `audit_log` (`crud/audit`, fail-soft: nunca rompe el flujo).
- `wrap-audit-user` inyecta en `crud/*audit-user*` el usuario de la sesión (`:anonymous` si no hay).

## 8. Checklist rápida

- [ ] `CGEN_SESSION_SECRET` definido en producción
- [ ] Password por defecto rotados (`lein database localdb` resiembra, o cambia en UI)
- [ ] Puerto: no exponer la app sin proxy/HTTPS (CSP asume `'self'`)
- [ ] `:rights` ajustados por entidad si hay usuarios con nivel U