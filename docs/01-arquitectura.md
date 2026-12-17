# 01 — Arquitectura: cómo encaja cada pieza

## Las capas

```
┌─────────────────────────────────────────────┐
│ re.jar (CGEN AI)  → genera el proyecto    │
└────────────────────┬────────────────────────┘
                     ▼
┌─────────────────────────────────────────────┐
│ PROYECTO GENERADO (tu aplicación)           │
│                                             │
│  resources/entities/*.edn   ← lo que EDITAS │
│  resources/config/app-config.edn            │
│  resources/migrations/*.sql  ← estructura BD │
│  src/<app>/{core,handlers,routes,menu}.clj  │
└────────────────────┬────────────────────────┘
                     ▼
┌─────────────────────────────────────────────┐
│ MOTOR CGEN (framework)  src/re/**         │
│  engine/{config,crud,query,render,router,   │
│         menu,scaffold}.clj                  │
│  models/{crud,form,grid,export,util,cdb}.clj│
│  routes/, tabgrid/, hooks/, i18n/, web/     │
└─────────────────────────────────────────────┘
```

- **El motor lee los `.edn` en tiempo de ejecución** (no se compilan). Cambias un `.edn` y recargas el navegador.
- **Dos ubicaciones del framework**: en el checkout aquí (`re-source/`) y dentro de cada proyecto generado (copia). La documentación vale para ambas.

## Flujo de una petición CRUD

```
Navegador  →  GET /admin/libros
   → core.clj (wrap-login, CSRF, cabeceras de seguridad)
   → engine/router.clj (find handler por ruta)
   → crud/query (usa :queries de libros.edn; aplica hooks before-load/after-load)
   → tabgrid/render-tabgrid (dibuja la grilla) o render.clj (formulario/dashboard) según los :fields
   → layout.clj (menú + layout) → HTML
```

Los pasos con hook se ejecutan también en **guardar** (`:before-save` → validación → `:after-save`) y **borrar** (`:before-delete` → `:after-delete`).

## Ciclo de vida de la configuración

1. `re.engine.config/load-entity-config` lee el EDN (desde `resources/entities/` o el jar).
2. `process-config` resuelve fn-refs (`:validation`, `:compute-fn`, `:fk-options-fn`, `:hooks` → Vars) y aplica defaults.
3. Se **cachea** en `config-cache` (atom). 
4. `GET /admin/reload-config` recarga todo sin reiniciar el servidor.

### Caché y recarga

| Función | Efecto |
|---------|--------|
| `reload-entity-config!` | Recarga una entidad |
| `reload-all!` / `clear-cache!` | Limpia la caché completa |
| `list-available-entities` | Lista entidades (file o jar) |

## Defaults que conviene saber de memoria

| Concepto | Default |
|----------|---------|
| Conexión de entidad (`:connection`) | `:default` |
| Derechos (`:rights`) | `["U" "A" "S"]` |
| Acciones (`:actions`) | `{:new true :edit true :delete true}` |
| Modo (`:mode`) | `:parameter-driven` |
| Orden en menú (`:menu-order`) | `999` |
| Categoría de menú (`:menu-category`) | `:admin` |
| Puerto de la app | `3000` (`:port` en app-config) |

## Archivos fuente clave del motor

| Archivo | Qué contiene |
|---------|--------------|
| `src/re/engine/config.clj` | Specs, defaults, caché, procesado (fuente canónica) |
| `src/re/engine/crud.clj` | Validación, hooks, save/delete, auditoría |
| `src/re/engine/query.clj` | Queries con hooks, paginación, búsqueda |
| `src/re/engine/render.clj` | Render de grid/forms/dashboard, opciones FK |
| `src/re/engine/router.clj` | Rutas dinámicas `/admin/:entity` |
| `src/re/engine/menu.clj` | Menú automático |
| `src/re/layout.clj` | Layout, navbar, temas, service worker |
| `src/re/config/loader.clj` | Carga de app-config y secretos |
| `src/re/models/crud.clj` | Capa JDBC, uploads, auditoría SQL |

## Notas de robustez

- **La validación de config está desactivada** (`validate-config` envuelta en `#_`): el framework carga los EDN sin rechazar claves desconocidas. Los `:label` pueden ser string o keyword i18n.
- **El framework se carga en runtime** desde el jar (se extrae por `re-build-id`); errores de sintaxis aparecen al boot, no al build.