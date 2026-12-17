# 02 — Configuración de entidades (referencia completa)

Una entidad se configura en un archivo `resources/entities/<nombre>.edn`. El archivo controla la pantalla CRUD completa de una tabla.

> **Fuente canónica:** `src/re/engine/config.clj` (specs `::entity-config`). Los defaults reales están en los comentarios de ese archivo y en `merge-defaults`.

## 1. Claves obligatorias

| Clave | Tipo | Descripción |
|-------|------|-------------|
| `:entity` | `keyword` | Nombre de la entidad (coincide con el nombre del `.edn`). Se usa para cachear la config y resolver `entities/<nombre>.edn`. |
| `:title` | `string` | Título humano; se muestra en menú y cabeceras. |
| `:table` | `string` | Nombre real de la tabla SQL. |

## 2. Claves opcionales (spec)

| Clave | Tipo | Default | Descripción |
|-------|------|---------|-------------|
| `:connection` | `keyword` | `:default` | Conexión de BD (resuelta contra `:connections` del app-config). |
| `:rights` | coll de `string` | `["U" "A" "S"]` | Niveles con acceso. `has-permission?` los consulta y el menú filtra por ellos. |
| `:fields` | coll de mapas | — | Definición de campos (ver [03-campos.md](03-campos.md)). |
| `:queries` | mapa | las escribe el generador/scaffold en el `.edn` | SQL custom: `:list`, `:get`, `:insert`, `:update`, `:delete` (string SQL o fn-ref). En runtime **no** se autogeneran: sin `:list` la grilla lanza `Query not defined`. Ver sección 4. |
| `:actions` | mapa | `{:new true :edit true :delete true}` | Cuáles botones CRUD mostrar. |
| `:hooks` | mapa | — | Los 6 hooks del ciclo de vida (ver [06-hooks.md](06-hooks.md)). |
| `:ui` | mapa | — | Overrides de render (ver sección 5). |
| `:subgrids` | coll de mapas | — | Subgrids del formulario padre (ver [05-subgrids.md](05-subgrids.md)). |
| `:mode` | `keyword` | `:parameter-driven` | `:parameter-driven`, `:generated` o `:hybrid`. El valor que escribe el scaffold es `:parameter-driven`. |
| `:audit?` | `boolean` | — | ⚠️ Declarado en spec pero **nadie lo lee**. La auditoría real se auto-detecta por columnas `created_by/created_at/modified_by/modified_at` (`has-audit-fields?`). |

## 3. Claves de menú (usadas por el motor, no en la spec)

| Clave | Default | Descripción |
|-------|---------|-------------|
| `:menu-order` | `999` | Posición dentro de la categoría. |
| `:menu-icon` | — | Clase de icono Bootstrap (ej. `"bi bi-book"`). |
| `:menu-hidden` / `:menu-hidden?` | `false` | Si es `true`, la entidad no aparece en el menú (sigue accesible por URL). |
| `:menu-category` | `:admin` | Categoría del menú (crea/nutre un desplegable). |
| `:menu-category-label` | — | Etiqueta de la categoría. |
| `:menu-category-order` | — | Orden de la categoría. |
| `:menu-category-icon` | — | Icono de la categoría. |
| `:dropdown-icon` | — | Icono preferido en el dropdown (cae a `:menu-icon`). |

Otras claves runtime: `:primary-key` (keyword o coll — PK compuesta), `:enhanced-tabgrid` (lo inyecta el motor cuando hay `:subgrids`; no se declara a mano), `:tabgrid-ui` (booleano `true` que inyecta `scaffold/enhancement.clj` — **nadie lo lee**), `:cascade-image-delete` (borra imágenes hijas en cascada).

## 4. Queries custom

```clojure
:queries {:list "SELECT lib.*, cat.nombre as categoria_nombre
                   FROM libros lib LEFT JOIN categorias cat
                   ON lib.categoria_id = cat.id ORDER BY lib.id DESC"
          :get "SELECT lib.*, cat.nombre as categoria_nombre
                   FROM libros lib LEFT JOIN categorias cat
                   ON lib.categoria_id = cat.id WHERE lib.id = ?"}
```

- `:list` alimenta la grilla (con paginación/búsqueda/filtros sobre el resultado).
- `:get` alimenta el formulario de edición (debe recibir el `id` como parámetro `?`).
- Si no defines queries, `get-query` lanza `Query not defined`: las queries por defecto las escribe el generador/scaffold en el `.edn` (`ensure-default-queries` existe pero **nadie la llama** — solo en un `comment`).
- Los valores pueden ser strings SQL o fn-refs.

## 5. `:ui` — overrides de render

```clojure
:ui {:grid-fn      mi.ns/mi-grid
     :form-fn      mi.ns/mi-form
     :dashboard-fn mi.ns/mi-dashboard
     :template     :alguna-plantilla}
```

| Clave | ¿Se usa en runtime? | Cómo |
|-------|---------------------|------|
| `:grid-fn` | ⚠️ | `render-grid` delegaría en `(custom-grid-fn entity rows)`, pero **nadie llama a `render-grid`** (la grilla la dibuja `tabgrid/render-tabgrid`): inerte hoy |
| `:form-fn` | ✅ | `render-form` delega en `(custom-form-fn entity row)` si existe |
| `:dashboard-fn` | ✅ | `render-dashboard` delega en `(custom-dashboard-fn entity rows)` si existe |
| `:template` | ⚠️ | Declarado en spec; `process-ui` no lo resuelve (solo `grid-fn`/`form-fn`/`dashboard-fn`) y ningún runtime lo lee. No inviertas tiempo. |

Fuente: `src/re/engine/render.clj` (líneas `~416`, `~487`, `~500`).

## 6. Acciones (`:actions`)

```clojure
:actions {:new true :edit false :delete true}
```

Control de botones por entidad (no por rol). Para permisos por rol usa `:rights`.

## 7. Ejemplo completo de referencia

```clojure
{:entity :libros
 :title "Libros"
 :table "libros"
 :connection :default
 :rights ["U" "A" "S"]
 :mode :parameter-driven
 :menu-order 130
 :menu-icon "bi bi-book"
 :menu-category :Biblioteca

 :fields [{:id :id :label "ID" :type :hidden}
          {:id :titulo :label "Título" :type :text :required? true :placeholder "Título del libro..."}
          {:id :categoria_id
           :label "Categoría"
           :type :fk
           :fk :categorias
           :fk-field [:nombre]
           :fk-can-create? true
           :hidden-in-grid? true}
          {:id :categoria_nombre :label "Categoría" :type :text :grid-only? true}
          {:id :status :label "Estado" :type :radio :value "disponible"
           :options [{:id "libros-disponible" :value "disponible" :label "Disponible"}
                     {:id "libros-prestado" :value "prestado" :label "Prestado"}]}]

 :queries {:list "SELECT lib.*, cat.nombre as categoria_nombre FROM libros lib LEFT JOIN categorias cat ON lib.categoria_id = cat.id ORDER BY lib.id DESC"
           :get "SELECT lib.*, cat.nombre as categoria_nombre FROM libros lib LEFT JOIN categorias cat ON lib.categoria_id = cat.id WHERE lib.id = ?"}

 :actions {:new true :edit true :delete true}

 :subgrids [{:entity :libros_autores
             :title "Autores"
             :foreign-key :libro_id
             :relationship-type :many-to-many
             :through-table :libros_autores
             :related-entity :autores
             :related-fk :autor_id}]}
```

En este ejemplo conviven: campos con tipos distintos, una FK con display y creación rápida, radio con `:options`, queries con JOIN y su campo companion `categoria_nombre` (decláralo como campo `:grid-only? true`: la grilla solo pinta los campos de `:fields`, el alias del SQL por sí solo no se muestra), y un subgrid N:M.

## 10. Ejemplos significativos (copiar y adaptar)

Los siguientes ejemplos muestran configuraciones reales que el motor soporta. Cada snippet es independiente; combínalos en tu `.edn`.

### 10.1 Validación por campo (`:validation`)

En el EDN:

```clojure
{:id :password
 :label "Contraseña"
 :type :password
 :required? true
 :validation :mi.app.hooks.usuarios/password-strong}
```

En el hook:

```clojure
(defn password-strong [value data]
  (cond
    (str/blank? (str value)) true
    (< (count (str value)) 8)
    {:message "La contraseña debe tener al menos 8 caracteres"}
    :else true))
```

Contrato de retorno: `true` (válido), `nil`/`false` (inválido genérico), `string` (mensaje literal) o mapa (`:message`, `:message-key`, `:error`, `:error-key`, `:params`).

### 10.2 Campo calculado (`:computed` + `:compute-fn`)

En el EDN:

```clojure
{:id :total
 :label "Total"
 :type :computed
 :compute-fn :mi.app.hooks.pedidos/calcular-total}
```

En el hook:

```clojure
(defn calcular-total [data]
  (* (or (:cantidad data) 0)
     (or (:precio_unitario data) 0)))
```

El campo es virtual: no necesita columna SQL y se recalcula al cargar y al guardar.

### 10.3 Opciones FK dinámicas (`:fk-options-fn`)

En el EDN:

```clojure
{:id :almacen_id
 :label "Almacén"
 :type :fk
 :fk :almacenes
 :fk-field [:nombre]
 :fk-header ["Almacén"]
 :fk-options-fn :mi.app.hooks.movimientos/get-almacenes
 :required? true}
```

En el hook:

```clojure
(defn get-almacenes [params]
  (let [producto-id (or (get params "producto_id") (:producto_id params))]
    (map (fn [{:keys [id nombre] :as row}]
           (assoc row :nombre (str nombre " (Stock " (stock producto-id id) ")")))
         (crud/Query ["select id, nombre from almacenes"]))))
```

### 10.4 Hook `:before-save` (enriquecer datos)

En el EDN:

```clojure
:hooks {:before-save :mi.app.hooks.pedidos/before-save}
```

En el hook:

```clojure
(defn before-save [params]
  (assoc params :fecha (or (:fecha params) (java.time.LocalDate/now))))
```

### 10.5 Subgrid (1:N)

En el EDN:

```clojure
:subgrids [{:entity :pedido_items
            :title "Items del pedido"
            :foreign-key :pedido_id
            :relationship-type :one-to-many}]
```

### 10.6 Override de render (`:ui`)

En el EDN:

```clojure
:ui {:form-fn :mi.app.ui.pedidos/formulario-pedido
     :dashboard-fn :mi.app.ui.pedidos/dashboard-pedido}
```

`:form-fn` y `:dashboard-fn` son los overrides realmente usados en runtime.

### 10.7 Queries con JOIN

En el EDN:

```clojure
:queries {:list "SELECT p.*, c.nombre as cliente_nombre
                  FROM pedidos p LEFT JOIN clientes c
                  ON p.cliente_id = c.id ORDER BY p.id DESC"
          :get "SELECT p.*, c.nombre as cliente_nombre
                FROM pedidos p LEFT JOIN clientes c
                ON p.cliente_id = c.id WHERE p.id = ?"}
```

Declara el campo companion como `:grid-only? true` para que la grilla lo pinte:

```clojure
{:id :cliente_nombre :label "Cliente" :type :text :grid-only? true}
```

### 10.8 Permisos, acciones y menú

En el EDN:

```clojure
:rights ["U" "A" "S"]
:actions {:new true :edit true :delete false}
:menu-order 120
:menu-icon "bi bi-receipt"
:menu-category :Ventas
```

### 10.9 Capacidad resumida

| Capacidad | Clave EDN | Dónde se implementa |
|---|---|---|
| Validación por campo | `:validation` | hook referenciado |
| Campo calculado | `:compute-fn` | hook referenciado |
| Opciones FK dinámicas | `:fk-options-fn` | hook referenciado |
| Lógica al guardar/borrar | `:hooks` | hooks del ciclo de vida |
| Render custom | `:ui` (`:form-fn`, `:dashboard-fn`) | funciones de render |
| Subgrids | `:subgrids` | configuración de relación |
| Queries custom | `:queries` | SQL o fn-ref |
| Permisos/acciones/menú | `:rights`, `:actions`, `:menu-*` | motor y menú |

## 8. Derivados automáticos (no los configures a mano)

| Función | Regla |
|---------|-------|
| `get-display-fields` | Primeros 7 campos + `:id` (máx. 8 columnas), ocultando `:hidden`, `:password` y `:hidden-in-grid?`. |
| `get-search-fields` | Solo `:text`, `:email`, `:textarea`, `:select` (búsqueda global `LIKE`). |
| `get-form-fields` | Quita `:grid-only?` y `:hidden-in-form?`; los campos virtuales se muestran como solo lectura salvo que se oculten. |

Los campos con `:compute-fn` son virtuales aunque su `:type` sea `:number`, `:decimal` u otro tipo; no deben declararse como columnas SQL. En formularios y grillas se ocultan de forma independiente con `:hidden-in-form? true` y `:hidden-in-grid? true`.

## 9. Errores comunes

- **Keyword mal escrito** (`:require?` en vez de `:required?`): se ignora en silencio (validate-config off). Revisa el renderizado.
- **`:label` como keyword desconocido**: el motor lo intenta traducir como clave i18n; si falta, muestra el nombre de la clave.
- **`:queries :get` sin `WHERE id = ?`**: la edición falla. Siempre filtra por PK. No elimines `:queries` esperando autogeneración — sin ella `get-query` lanza `Query not defined`; corrige la sentencia (o restaura las queries originales del `.edn`).