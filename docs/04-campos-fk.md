# 04 — Campos FK: todas las opciones

> **Fuente canónica:** `src/re/engine/config.clj` (spec `::field`, atributos FK), `src/re/engine/render.clj` (`fk-options`, `load-fk-options`), `src/re/routes/fk_api.clj`.

Un campo `:type :fk` se renderiza como `<select>` con el/los valor(es) de **display** de la fila referenciada. Ejemplo mínimo:

```clojure
{:id :categoria_id
 :label "Categoría"
 :type :fk
 :fk :categorias            ; entidad referenciada
 :fk-field [:nombre]        ; columna(s) que se muestran
 :fk-can-create? true       ; botón "+" para crear la referenciada
 :hidden-in-grid? true      ; la grilla muestra la etiqueta, no el id
}
```

## 1. Todas las claves FK

| Clave | Tipo | Descripción |
|-------|------|-------------|
| `:fk` | keyword o string | Entidad/tabla referenciada. **Obligatoria.** |
| `:fk-field` | keyword o coll de keywords | Campo(s) de display. Uno → texto simple. Varios → concatenación con `:fk-separator`. |
| `:fk-dependent-fields` | coll de keywords | Campos que se refrescan en cascada cuando cambia esta FK (`fk-dependent.js`). |
| `:fk-parent` | keyword | FK padre para cascadas anidadas. |
| `:fk-options-fn` | fn-ref | Función que genera las opciones dinámicamente (reemplaza la query). |
| `:fk-can-create?` | boolean | Muestra botón "+" → modal de creación del registro referenciado. |
| `:fk-form-fields` | coll de keywords | Campos que se muestran en ese modal de creación (por defecto = `:fk-field`, las mismas columnas de display — `render.clj`). |
| `:fk-sort` | keyword o coll | Orden del dropdown (ORDER BY). |
| `:fk-filter` | coll | Filtro `[campo valor]` aplicado a las opciones (WHERE). |
| `:fk-separator` | string | Separador para `:fk-field` compuesto. |
| `:fk-header` | coll de strings | **Cabeceras de columna** para `:fk-field` compuesto (header no seleccionable + alineación estilo tabla). Ver sección 4. |

## 2. Cómo se construyen las opciones

El motor (`load-fk-options`) genera SQL de forma segura:

```sql
SELECT id, <cols> FROM <tabla>
[WHERE <campo> = ?]        -- si hay :fk-filter completo [campo valor]
[ORDER BY ...]             -- si hay :fk-sort
```

- `:fk-filter` necesita el **par `[campo valor]`**: con un solo elemento no hay `valor` y el `WHERE` no se genera.
- Orden por defecto: en `/api/fk-options` es `(first :fk-field)` (`fk_api.clj`); en el **render inicial** (`load-fk-options`) no se emite `ORDER BY` sin `:fk-sort` — el orden es el natural de la BD.
- El JS hace `GET /api/fk-options?entity=...&field=...&fk-fields=...` para poblar/repoblar el select (misma construcción de opciones que el render inicial).

## 3. Display compuesto y separador

```clojure
{:id :producto_id
 :label "Producto"
 :type :fk
 :fk :productos
 :fk-field [:nombre :stock]
 :fk-separator " — "}
```

→ Opciones tipo `"El principito — 120"`. Sin `:fk-separator`, el separador por defecto es `" — "` (guión largo entre espacios — `render.clj` y `fk_api.clj`); no se concatenan pegados ni con un simple espacio.

## 4. `:fk-header` — dropdown con tabla real (NUEVO)

Cuando `:fk-field` tiene **varias columnas** y defines `:fk-header` con una etiqueta por columna, el campo se renderiza como un **componente dropdown con tabla HTML real** (en lugar del `<select>` nativo relleno con espacios):

```clojure
{:id :producto_id
 :label "Producto"
 :type :fk
 :fk :productos
 :fk-field [:nombre :stock]
 :fk-separator " — "                     ; separador visual en el trigger y columnas
 :fk-header ["Producto" "Stock"]}
```

Cómo funciona exactamente:

1. **Componente visual**: Se genera un `div.fk-table-select` que contiene:
   - Un `<input type="hidden" name="producto_id">` para el submit del formulario.
   - Un botón trigger (`.form-select`) que muestra el valor seleccionado (p.ej. `Alfajor — 12`).
   - Un menú desplegable con una `<table class="table table-sm">` con `<thead>` (las etiquetas de `:fk-header`) y `<tbody>` (una fila por opción, celdas por columna).

2. **La opción header** sigue existiendo internamente (`value="__fk_header__"`, `disabled`, `header: true`) y sus `:cells` alimentan el `<thead>`. No es seleccionable.

3. **Cada fila de datos** lleva `data-fk-value="<id>"` y celdas `<td>` con los valores crudos (`:cells` sin padding). Al hacer click, se actualiza el hidden input, el label del trigger y se dispara evento `change` para que los dependientes (`:fk-dependent-fields`) reaccionen.

4. **`:fk-separator`** controla cómo se unen las celdas en el label del trigger (p. ej. `" — "` o `" | "`). En la tabla cada columna es una celda independiente.

**La bandera `:fk-aligned?` se activa sola** cuando hay `:fk-header` y `:fk-field` es un **vector no vacío** (una o varias columnas — `aligned-fk-header?` en `render.clj`, probado en `fk_options_test.clj`). No la declares a mano.

### Reglas de activación (importantes)

- Requiere **`:fk-header` definido** y `:fk-field` como **vector no vacío** — aunque tenga **1 sola columna** (el vector `[:nombre]` sí activa; la keyword suelta `:nombre`, no).
- Sin `:fk-header`, o con `:fk-field` que no es vector (keyword suelta / ausente), el comportamiento es el de siempre: `<select>` nativo (retrocompatibilidad total).
- Con cabecera, la opción `__fk_header__` (`disabled`) se emite **también con 1 columna**; el componente `fk-table-select` (1 o N columnas) se pinta desde `form.clj` cuando `:fk-aligned?` es true. La misma lógica corre en el render inicial y en `/api/fk-options` (recarga AJAX), así que la tabla sobrevive al refresco tras guardar/crear.
- Los temas oscuros (Quartz, Superhero, Darkly, Cyborg) están soportados con variables CSS.

### Ejemplo con el modal de creación

```clojure
{:id :producto_id
 :label "Producto"
 :type :fk
 :fk :productos
 :fk-field [:nombre :stock]
 :fk-header ["Producto" "Stock"]
 :fk-separator " — "
 :fk-can-create? true
 :fk-form-fields [:nombre :precio :stock]}
```

## 5. Dependencias en cascada (`:fk-dependent-fields`)

```clojure
{:id :estado_id
 :label "Estado"
 :type :fk
 :fk :estados
 :fk-dependent-fields [:municipio_id]   ; cuando cambia estado_id, se refresca municipio_id
 :fk-filter [:tipo "NACIONAL"]}         ; par [campo valor] → WHERE tipo = 'NACIONAL'
```

El JS (`fk-dependent.js`) repuebla los campos dependientes con `GET /api/fk-options?parent-field=...&parent-value=...`. Si la opción correspondiente al valor actual **sigue en la respuesta**, se marca como seleccionada (`selected`/`active`); si ya no está en el listado, **no se re-inserta** (el select queda sin esa opción — no hay reinclusión deshabilitada).

## 6. `:fk-options-fn` — opciones 100% dinámicas

```clojure
:fk-options-fn :mi.proyecto.hooks.catalogos/opciones-estados
```

En EDN debe ser un keyword namespaced. La función **se invoca solo en `/api/fk-options`** (`invoke-options-provider` en `fk_api.clj`), recibiendo el **mapa de `params` de la petición**, y devuelve **filas** (mapas con `:id` y las columnas de `:fk-field`); la API las formatea a `{:value ... :label ...}`. El render inicial **no** la invoca: ahí las opciones salen de `populate-fk-options` (SQL) — solo el repoblado AJAX del JS usa el fn.

## 7. API de FK (endpoints)

| Ruta | Método | Función | Descripción |
|------|--------|---------|-------------|
| `/api/fk-options` | GET | `get-fk-options` | Opciones del select (params: `entity`, `field`, `parent-field`, `parent-value`, `options-fn`, `fk-fields`). Retorna `{:ok true :options [{:value ... :label ...}]}`. |
| `/api/fk-create` | POST | `create-fk-record` | Crea el registro referenciado desde el modal (`data` JSON). Retorna `{:ok true :new-id ... :new-label ...}` o `{:ok false :errors ...}`. |
| `/api/fk-modal-config` | GET | `get-fk-modal-config` | Config del modal: `:form-fields` + `:form-html` renderizado en servidor. |

## 8. Errores comunes

- **`sort-by (or (:fk-sort fk-config) (first fk-fields))` con `fk-fields` vacío** → error y `:options []`. El JS siempre envía `fk-fields`; si llamas a la API a mano, pásalos.
- **`fk-field` a una columna inexistente** → columnas vacías; revisa el nombre en la tabla.
- **`:fk-header` sin `:fk-field`** (o con keyword suelta, no vector) → `aligned-fk-header?` es false: se ignora y vuelve al `<select>` normal. Con `:fk-field` de **1 columna en vector** sí se usa (opción `__fk_header__` + dropdown tabla de 1 columna).