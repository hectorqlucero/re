# 09 — Dashboard, reportes y exportación

> **Fuente canónica:** `src/re/engine/render.clj` (`render-dashboard`, `render-report`), `src/re/models/grid.clj` (`build-dashboard`, `build-report`, export), `src/re/models/export.clj` (`rows->csv`, `rows->pdf`).

## 1. Dashboard de entidad

Cada entidad puede tener un dashboard de **solo lectura** en `GET /dashboard/<entidad>`:

```clojure
;; Si la entidad define :ui :dashboard-fn, se usa esa fn:
:ui {:dashboard-fn mi.ns/mi-dashboard}

;; Si no, se renderiza automáticamente (grid/build-dashboard):
;;   → tabla de solo lectura + tarjetas de campos, lista de detalle
```

`render-dashboard [request title entity rows]`:
1. Si existe `:ui :dashboard-fn`, delega en ella.
2. Si no, `grid/build-dashboard` arma la vista solo-lectura con los display-fields.

## 2. Reportes

`render-report` existe en `render.clj` pero **no tiene llamadores**: los reportes del proyecto construyen la vista con `grid/build-report` desde sus handlers (`handlers/reportes/controller.clj`, `handlers/reports/view.clj`), que añade:

- Botones de **exportación**: `?export=csv` / `?export=pdf`.

```clojure
;; En router.clj (handle-dashboard):
GET /dashboard/<entidad>?export=csv → (export/rows->csv rows fields)
GET /dashboard/<entidad>?export=pdf → (export/rows->pdf title rows fields)
```

- **CSV**: firma `[rows fields]` — cabecera fija con las etiquetas de `fields` y defaults de `clojure.data.csv` (sin opciones de header opcional, comillas ni charset).
- **PDF**: `[title rows fields]` — solo título + tabla apaisada `:letter`; sin fecha ni columnas de imagen.

Columnas de tipo `:file/:pdf/:document` se exportan como **enlace** seguro en CSV.

## 3. Dashboards/reportes generados por CGEN AI (producto)

Desde `re.jar` se generan dashboards y reportes **a medida** en un proyecto existente:

```bash
java -jar re.jar --dashboard --path /tmp/mitienda -d "KPIs: ... Graficos: ..." [--charts 8 --kpis 6]
java -jar re.jar --reports --path /tmp/mitienda -d "Reportes de ventas: ..."
```

- **`--dashboard`**: sin `-d` escanea el proyecto y genera dashboard automático (KPIs/gráficos por tabla); con `-d` usa IA y luego **valida las consultas contra la BD real** del proyecto (Solo aprende si el dashboard generado pasa la validación). Escribe **directamente** los handlers MVC + queries (`src/<proj>/handlers/dashboard/{controller,model,view}.clj`); **no existe** ningún `resources/dashboards/*.edn` intermedio.
- **`--reports`**: sin `-d` genera un reporte de solo lectura por cada tabla desde las **migraciones** (sin tocar la BD); con `-d` los diseña la IA y los **valida contra la BD del proyecto**.

Ambos escriben en el proyecto `src/<proj>/handlers/dashboard/{controller,model,view}.clj` (dashboard) o `src/<proj>/reports/<nombre>/{controller,model,view}.clj` (reportes), más rutas y un ítem de menú. Son operaciones de un proyecto existente (requieren `--path`).

## 4. Diferencias clave (tabla)

| Aspecto | Dashboard | Reporte |
|---------|-----------|---------|
| Ruta generada | `/dashboard/...` | `/reports/...` |
| Lectura | Solo lectura | Solo lectura |
| Exportación | CSV/PDF (`GET /dashboard/<entidad>?export=csv\|pdf`) | CSV/PDF |
| Fuente sin `-d` | Escaneo del proyecto | Migraciones del proyecto |
| Validación IA | Contra BD real | Contra BD real |
| Dónde acaba | `handlers/dashboard/{controller,model,view}.clj` | `reports/<nombre>/{controller,model,view}.clj` |

## 5. Panel de la inmobiliaria (`GET /panel`)

Página **operativa** (no solo lectura) para el día a día de la inmobiliaria: concentra en una sola pantalla los movimientos que haría un posible cliente (pedir información, comprar, rentar) sin recorrer los grids de `/admin`.

- **Fuente canónica:** `src/re/handlers/panel/{controller,model,view}.clj`, rutas en `src/re/routes/proutes.clj`.
- **Menú:** ítem `PANEL` (`src/re/menu.clj`, `custom-nav-links`, derechos `"U"`).

Qué contiene:

| Zona | Qué hace |
|------|----------|
| 6 KPIs | Propiedades activas, citas hoy, ofertas por decidir, clientes del mes, contratos activos, pagos por cobrar → cada uno enlaza a su grid |
| **Agenda** | Citas `programada`/`confirmada` hasta 7 días; las atrasadas se marcan en rojo. Un clic las mueve a **Realizada** o **Cancelada** |
| **Ofertas por decidir** | Ofertas `pendiente`; un clic las mueve a **Aceptada** o **Rechazada** |
| **Altas rápidas** | 3 forms: registrar cliente, agendar cita, registrar oferta |
| **Propiedades disponibles** | Cards de `disponible`/`reservado` con precio, CP, agente y acceso al formulario de edición |

Rutas (todas con CSRF vía `re.web.csrf/csrf-field`):

| Ruta | Método | Handler |
|------|--------|---------|
| `/panel` | GET | `panel/main` |
| `/panel/cliente` | POST | `panel/nuevo-cliente` |
| `/panel/cita` | POST | `panel/nueva-cita` |
| `/panel/oferta` | POST | `panel/nueva-oferta` |
| `/panel/cita-estado` | POST | `panel/cita-estado` |
| `/panel/oferta-estado` | POST | `panel/oferta-estado` |

Los POST exitosos hacen **redirect a `/panel`** (PRG); si la validación o el guardado fallan, se vuelve a renderizar el panel con una alerta (no hay página de error). El modelo usa `crud/process-regular-form` para los altas y `crud/Save` para mover estatus.