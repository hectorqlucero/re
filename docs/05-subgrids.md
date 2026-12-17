# 05 — Subgrids (relaciones 1:1, 1:N, N:M)

> **Fuente canónica:** `src/re/engine/config.clj` (spec `::subgrid`), `src/re/tabgrid/`, `src/re/engine/crud.clj`.

Un **subgrid** muestra los registros relacionados dentro del formulario del registro padre, en un acordeón (pestaña). Se configura en `:subgrids` de la entidad padre.

## 1. Claves (spec `::subgrid`)

### Obligatorias

| Clave | Tipo | Descripción |
|-------|------|-------------|
| `:entity` | `keyword` | Entidad hija. |
| `:foreign-key` | `keyword` o mapa | Columna que une hija↔padre. Keyword simple (`:libro_id`) en el caso normal; mapa `{:table t :column c}` cuando el scaffold necesita explicitar. |

### Opcionales

| Clave | Tipo | Descripción |
|-------|------|-------------|
| `:title` | `string` | Título del panel. |
| `:href` | `string` | Enlace opcional. |
| `:icon` | `string` | Icono Bootstrap. |
| `:label` | `string` | Etiqueta del acordeón. |
| `:relationship-type` | `keyword` | `:one-to-one`, `:one-to-many` (default), `:many-to-many`. |
| `:through-table` | `keyword` | **Entidad** de la tabla pivote (para N:M): se resuelve con `get-entity-config` (`tabgrid/handlers.clj`), no es un nombre de tabla crudo. Default: la propia `:entity` del subgrid. |
| `:related-entity` | `keyword` | Entidad del "otro lado" (para N:M). **Obligatorio en la práctica para `:many-to-many`**: `render-m2m-card` hace `(name (:related-entity subgrid))` y falla sin él. En 1:1 / 1:N no se usa. |
| `:related-fk` | `keyword` | Columna FK en la tabla pivote hacia la entidad relacionada (para N:M). |

El scaffold también rellena `:actions` de la entidad hija al generarlo; **no** escribe `:primary-key` en el `.edn` (si falta, la PK por defecto es `id`).

## 2. Los 3 tipos de relación

```clojure
;; 1:1 — un hijo por padre
{:entity :usuarios_perfil
 :title "Perfil"
 :foreign-key :user_id
 :relationship-type :one-to-one}

;; 1:N — muchos hijos por padre (el más común)
{:entity :prestamos
 :title "Préstamos"
 :foreign-key :miembro_id
 :relationship-type :one-to-many}

;; N:M — a través de tabla pivote
{:entity :libros_autores      ; entidad pivote
 :title "Autores"
 :foreign-key :libro_id
 :relationship-type :many-to-many
 :through-table :libros_autores
 :related-entity :autores     ; el otro lado
 :related-fk :autor_id}
```

### Badges del TabGrid

Según `:relationship-type` se muestra una tarjeta con badge `M:M`, `1:1` o `1:N`.

## 3. Comportamiento del motor

| Aspecto | Comportamiento |
|---------|----------------|
| Borrado del padre | `delete-record` borra la fila padre, limpia los **archivos** de los hijos 1:1/1:N y borra las filas de la **tabla pivote** N:M (`crud.clj`); las filas hijas 1:1/1:N las elimina la BD en cascada (FK `ON DELETE CASCADE`). |
| Acciones | En 1:N se permite editar/borrar hijos; en 1:1 **editar el hijo** (y "Nuevo" si aún no existe); en N:M **disociar** (`/tabgrid/dissociate`) y **pivot-form** si la pivote tiene atributos editables. |
| Refresco | `?active_tab=<tab>` auto-expande el acordeón al volver del guardado; `#sg-row-...` hace scroll al registro editado. |
| Búsqueda | Barra persistente dentro del panel (guarda filtro en `sessionStorage` por `entity-subentity`). |
| Detección por scaffold | `get-referencing-tables` (FKs salientes), `junction-table?`, `classify-subgrid-relationship` (decide el tipo), `generate-subgrids`. |

## 4. Endpoints TabGrid

| Ruta | Función |
|------|---------|
| `GET /tabgrid/load-subgrid` | Fila de subgrid |
| `GET /tabgrid/get-parent` | Datos del padre |
| `POST /tabgrid/dissociate` | Desvincular (N:M) |
| `GET /tabgrid/pivot-form` | Formulario de la fila pivote |
| `GET /tabgrid/m2m-pane` | Panel N:M |
| `GET /tabgrid/subgrid-pane` | Panel 1:1 / 1:N |
| `POST /tabgrid/save-pivot` | Guardar fila pivote |
| `GET /tabgrid/link-form` + `POST /tabgrid/link-save` | Vincular registros **N:M** (insertan filas en la tabla pivote — `handle-link-form`/`handle-link-save` validan con `validate-m2m-params`) |

## 5. Re-scaffold y fusión

`merge-subgrid-configs` al re-scafollear: las relaciones nuevas se agregan y las existentes se enriquecen con `:relationship-type`/`:related-fk` si faltan; **no** se pierden las customizaciones del usuario.