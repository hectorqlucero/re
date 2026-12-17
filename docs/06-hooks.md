# 06 — Hooks de ciclo de vida

> **Fuente canónica:** `src/re/engine/config.clj` (spec `::hooks`), `src/re/engine/crud.clj`, `src/re/engine/query.clj`.

Los hooks son **funciones que se ejecutan alrededor de las operaciones CRUD**. Se configuran en el mapa `:hooks` de la entidad.

## 1. Los 6 puntos (únicos que existen)

| Hook | Cuándo | Firma | Retorno usado |
|------|--------|-------|---------------|
| `:before-load` | Antes de leer datos (listado y detalle) | `(fn [params])` | Los `params` (modificados) |
| `:after-load` | Después de leer (listado y detalle) | `(fn [rows params])` | Las `rows` (modificadas) |
| `:before-save` | Antes de validar/guardar | `(fn [params])` | El mapa de datos a guardar |
| `:after-save` | Después de guardar con éxito | `(fn [row result])` | Ignorado |
| `:before-delete` | Antes de borrar | `(fn [id row])` | Ignorado (lanza excepción para abortar) |
| `:after-delete` | Después de borrar con éxito | `(fn [id row result])` | Ignorado |

> ⚠️ No existen `before-validate`, `after-query`, `on-error` ni otros hooks "inventados". Si necesitas validación custom, usa `:validation` de cada campo o `:before-save`.

## 2. Formas de referenciar la función

```clojure
:hooks {:before-save :mi.app.hooks.libros/before-save   ; keyword namespaced (recomendado)
  :after-load  :mi.app.hooks.libros/after-load
  :before-delete :mi.app.hooks.libros/before-delete}
```

En `resources/entities/*.edn`, los hooks deben ser keywords namespaced: EDN no evalúa funciones inline ni convierte símbolos en Vars. El motor resuelve el keyword haciendo `require` del namespace + `ns-resolve` (devuelve un Var). Los EDN generados por el scaffold apuntan a `:mi.app.hooks.<entidad>/<hook>`.

## 3. Ejemplo de configuración

```clojure
{:entity :prestamos
 :hooks {:before-save :mi.app.hooks.prestamos/before-save
         :before-delete :mi.app.hooks.prestamos/before-delete}}
```

```clojure
;; src/mi/app/hooks/prestamos.clj
(ns mi.app.hooks.prestamos)

(defn before-save [params]
  ;; valida / enriquece antes de guardar
  (assoc params :fecha (or (:fecha params) (java.time.LocalDate/now))))

(defn before-delete [_id row]
  (when (:activo row)
    (throw (ex-info "No se puede borrar un préstamo activo" {:id (:id row)}))))
```

## 4. Orden exacto de una operación

**Save** (`save-record`): `:before-save` → `prepare-data` (defaults + validación) → campos audited (`created_by`...) → SQL insert/update → `:after-save`.

**Delete** (`delete-record`): lee la fila previa (para pasarla a los hooks) → `:before-delete` → borrado → limpieza de hijos (1:1/1:N) y pivotes (N:M) → `:after-delete` (solo si el borrado tuvo éxito).

**Load** (`list-with-hooks` / `get-with-hooks`): `:before-load` sobre params → ejecuta query → `:after-load` sobre filas → `apply-file-links` (convierte columnas `:file/:pdf/:document` en enlaces).

## 5. API de hooks del motor (para usar desde handlers custom)

| Función | Descripción |
|---------|-------------|
| `save-record [entity data & [opts]]` | Guarda con hooks. `opts` es **un mapa** (`{:conn :skip-hooks? :skip-validation? :user-id}`) — no pares keyword/valor sueltos. Retorna `{:success <resultado de build-form-save> :data ...}` (truthy, normalmente el id insertado — no un `true` literal) o `{:success false :errors [...]}` (validación fallida). |
| `delete-record [entity id & [opts]]` | Borra con hooks (`opts` = mapa, mismas claves que save-record). |
| `save-batch` / `delete-batch` | Multi-registro: `save-batch` → `{:success n :failed m :errors [...]}`; `delete-batch` → solo `{:success n :failed m}` (aunque su docstring prometa `:errors`, el mapa no lo incluye). |
| `soft-delete [entity id]` | `UPDATE ... SET deleted_at = NOW()` (fallback `deleted = TRUE`). |
| `record-exists?` / `count-records` | Comprobaciones. |
| `list-with-hooks` / `get-with-hooks` | Lecturas con hooks (soporta PK compuesta separada por `|`). |
| `custom-query [entity query-name & [params opts]]` | Ejecuta una de las `:queries` de la entidad; `params` es un **vector** de parámetros posicionales (`(custom-query :libros :buscar ["%a%"])`). |

## 6. Stubs generados por el scaffold

`lein scaffold <tabla>` (con hooks activos) genera el stub `hooks/<entidad>.clj` y **conecta** el mapa `:hooks` en el EDN. El modo `--ai` propone hooks con Ollama, los confirma y **aprende** de los aprobados. Heurísticas por nombre de columna: `:password-col` (hash), `:slug-col`/`:slug-source` (slugify), `:token-col` (UUID) — siempre `cond->` defensivo que solo rellena vacíos.

## 7. Auditoría (cómo se relaciona)

La auditoría **no es un hook**: `crud/audit` inserta en `audit_log` automáticamente si la tabla tiene las columnas `created_by, created_at, modified_by, modified_at`. Fail-soft: nunca lanza aunque falle.