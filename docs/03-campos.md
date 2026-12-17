# 03 — Campos: los 18 tipos y todas sus opciones

> **Fuente canónica:** `src/re/engine/config.clj` (spec `::field`) y `src/re/engine/render.clj`.
> Un campo es un mapa dentro de `:fields` de la entidad.

## 1. Claves del campo (spec `::field`)

### Obligatorias

| Clave | Tipo | Descripción |
|-------|------|-------------|
| `:id` | `keyword` | Identificador; coincide con la columna SQL salvo en campos virtuales. |
| `:label` | `string` o `keyword` | Etiqueta visible. Si es keyword, se resuelve como clave i18n. |
| `:type` | `keyword` | Uno de los 18 tipos de la sección 3. |

### Opcionales globales (aplican a cualquier tipo)

| Clave | Tipo | Descripción |
|-------|------|-------------|
| `:required?` | `boolean` | Exige valor. Default `false`, excepto `:password` → `true`. |
| `:placeholder` | `string` | Texto de ayuda dentro del input. |
| `:value` | `any` | Valor por defecto / inicial. |
| `:options` | coll de mapas | Para `:select`/`:radio`/`:checkbox`: `{:value V :label L}` (+ `:id` para el `for` del radio, `:disabled`). |
| `:validation` | fn-ref | Validador custom. En EDN usa un keyword namespaced; contrato en sección 4. |
| `:compute-fn` | fn-ref | Calcula un valor virtual al cargar filas y antes de guardar (sección 5). No se persiste como columna. |
| `:hidden-in-grid?` | `boolean` | Oculta la columna en la grilla. |
| `:grid-only?` | `boolean` | Solo grilla; excluido del formulario. |
| `:hidden-in-form?` | `boolean` | Excluido del formulario (sigue en grilla). |
| `:foreign-key` | `keyword` o mapa | Metadata de scaffold: keyword (columna, subgrids) o `{:table t :column c}` (campos FK). |

### FK (común para campos `:type :fk`) — ver [04-campos-fk.md](04-campos-fk.md)

`:fk`, `:fk-field`, `:fk-parent`, `:fk-dependent-fields`, `:fk-options-fn`, `:fk-can-create?`, `:fk-form-fields`, `:fk-sort`, `:fk-filter`, `:fk-separator`, `:fk-header`.

### ⚠️ Claves documentadas pero SIN efecto en el render automático

`:min`, `:max`, `:step`, `:pattern`, `:maxlength`. El generador HTML5 genérico (`models/form.clj`) las soporta si llamas a `build-field` directo, pero **el motor (`render-field`) no las propaga desde la config**. El único caso vivo: `step="0.01"` fijo para `:decimal`. No gastes tiempo configurándolas en el EDN (puede cambiar en futuras versiones; verifica tu versión del framework).

## 2. Tipos de campo (los 18 exactos)

| Tipo | HTML | Tipos SQL típicos | Buscable | Editable | Comentarios |
|------|------|-------------------|:--------:|:--------:|-------------|
| `:text` | `<input type=text>` | VARCHAR/CHAR/TINYTEXT | ✅ | ✅ | Convención por nombre: `phone`, `url`, `link`... |
| `:email` | `<input type=email>` | TEXT | ✅ | ✅ | Convención: `email`, `mail`, `e_mail`. |
| `:password` | `<input type=password>` | TEXT | ✗ | ✅ | Oculto en grilla; `:required? true` por defecto. |
| `:date` | `<input type=date>` | DATE | ✗ | ✅ | |
| `:datetime` | `<input type=datetime-local>` | DATETIME/TIMESTAMP | ✗ | ✅ | |
| `:time` | `<input type=time>` | TIME | ✗ | ✅ | En spec y render, pero el scaffold lo detecta como `:text`. |
| `:number` | `<input type=number>` | INT/INTEGER/BIGINT | ✗ | ✅ | |
| `:decimal` | `<input type=number step=0.01>` | DECIMAL/NUMERIC/FLOAT | ✗ | ✅ | |
| `:select` | `<select>` | TEXT/INTEGER | ✅ | ✅ | Requiere `:options`. `:options` también acepta keyword = fn-ref. |
| `:radio` | radio group | TEXT | ✗ | ✅ | Requiere `:options`. |
| `:checkbox` | `<input type=checkbox>` | BOOLEAN/BIT | ✗ | ✅ | `:options` con 2 elementos: [on off]; el 2º es el default off. |
| `:textarea` | `<textarea>` | TEXT/LONGTEXT | ✅ | ✅ | Convención: `description`, `comment`, `nota`... |
| `:file` | `<input type=file accept=image/*>` | TEXT | ✗ | ✅ | Guarda la ruta; validación de extensión/tamaño en server. |
| `:pdf` | `<input type=file accept=.pdf>` | TEXT | ✗ | ✅ | |
| `:document` | `<input type=file>` | TEXT | ✗ | ✅ | Exts: doc, docx, txt, odt. |
| `:hidden` | `<input type=hidden>` | — | ✗ | (programático) | PKs y valores precargados. |
| `:computed` | solo lectura | sin columna | ✗ | ✗ | Virtual; configura `:compute-fn` para calcular el valor. |
| `:fk` | `<select>` | `<x>_id` INTEGER + FK | ✗ | ✅ | Ver [04-campos-fk.md](04-campos-fk.md). |

> **No son tipos válidos** (aparecen en iconos/colores de tabgrid o en documentación vieja): `:lookup`, `:money`, `:currency`, `:percentage`, `:image`, `:phone`, `:url`. Usa los 18 de la tabla.

## 3. Búsqueda y visibilidad (reglas globales)

| Regla | Aplicación |
|-------|-----------|
| Buscables | Solo `:text`, `:email`, `:textarea`, `:select`. La búsqueda usa `LIKE`. |
| Display en grilla | Primeros 7 campos + `:id` (máx. 8 columnas). |
| Ocultos en grilla por tipo | `:hidden`, `:password`; por config: `:hidden-in-grid? true`. |
| Ocultos en formulario | `:grid-only? true`, `:hidden-in-form? true`. Los campos virtuales/`:computed` se muestran de solo lectura por defecto. |
| Archivos | `:file`/`:pdf`/`:document` se enlazan y muestran como imagen/link (extensiones de imagen → `<img>` con zoom). |

## 4. Validación en servidor (crud.clj)

`validate-fields` corre **en el save**, sin importar el HTML del cliente.

### a) `:required?`
Lanza error si el valor es nil/vacío. **Excepción:** en updates, `:file`/`:pdf`/`:document` no exigen valor (el previo vive en BD).

### b) `:validation` — contrato de retorno documentado

En un archivo EDN, referencia la función con un keyword namespaced, por ejemplo `:mi.proyecto.validacion/validar-clave`. La función recibe `[value data]`; una forma `(fn ...)` escrita en EDN es solo una lista y no se ejecuta.

| Retorno | Significado |
|---------|-------------|
| `true` | Válido |
| `nil` o `false` | Inválido (mensaje i18n `:validation/invalid-data`) |
| `string` (no vacío) | Mensaje literal mostrado al usuario |
| mapa | `{:message ...}` · `{:message-key ...}` · `{:error ...}` · `{:error-key ...}` (+ `:params` para interpolación i18n) |

### c) Tipos de fn-ref

En mapas Clojure construidos en código, los fn-refs pueden ser una `fn`, un `Var` o un keyword namespaced. En `resources/entities/*.edn`, usa keywords namespaced (`:mi.ns/mi-fn`); `process-config` los resuelve a Vars. EDN no evalúa formas `fn` ni convierte símbolos en Vars.

```clojure
{:id :password
 :type :password
 :validation :mi.proyecto.validacion/password-strong}
```

## 5. `:compute-fn` — campos calculados

```clojure
{:id :total
 :label "Total"
 :type :computed
 :compute-fn :mi.proyecto.hooks.pedidos/calcular-total}
```

- Un campo con `:type :computed` o con `:compute-fn` es virtual: no necesita una columna SQL y su valor no se guarda en la tabla.
- Sin `:hidden-in-form? true` aparece de solo lectura en formularios; sin `:hidden-in-grid? true` aparece en grillas. Las dos opciones de ocultación son independientes.
- La función recibe el mapa de la fila al cargar listados/detalles y antes de guardar el formulario. En formularios, los valores `:number` y `:decimal` se convierten a `BigDecimal` solo en el mapa entregado a la función; los valores originales se conservan para validación y persistencia.
- El valor calculado no se actualiza en vivo mientras se editan otros controles del navegador; vuelve a calcularse en el servidor al guardar o al cargar la fila.
- `:type :number`/`:decimal` con `:compute-fn` sigue siendo válido y se renderiza de solo lectura. Para un campo derivado nuevo, `:type :computed` expresa mejor su propósito; el valor devuelto puede seguir siendo numérico.

## 6. `:options` detallado

```clojure
:options [{:value "pendiente" :label "Pendiente"}
          {:value "pagado"    :label "Pagado"
           :id "pedidos-pagado"  ; opcional: id del input (para el <label for>)
           :disabled true}]      ; opcional
```

- Para `:select` y `:radio` se renderizan desde aquí.
- Para `:checkbox`, `:options` define valor on (1º) y off (2º).
- Si `:options` es un keyword (ej. `:options mi.ns/opciones`), el motor lo resuelve como fn-ref (solo tipos no-FK) para generar opciones dinámicas.

## 7. Correspondencias del scaffold (cómo elige el tipo)

| Columna SQL / nombre | Tipo detectado |
|----------------------|----------------|
| `email`, `mail`, `e_mail` | `:email` |
| `password`, `passwd`, `pwd` | `:password` |
| `phone`, `tel`, `mobile`, `cell` | `:text` |
| `url`, `website`, `link`, `uri` | `:text` |
| `description`, `comment`, `note`, `memo`, `text` o VARCHAR/CHAR > 255 | `:textarea` |
| `DATE` | `:date` |
| `DATETIME`/`TIMESTAMP` | `:datetime` |
| INT/INTEGER/BIGINT/SMALLINT/TINYINT | `:number` |
| DECIMAL/NUMERIC/FLOAT/DOUBLE/REAL | `:decimal` |
| BOOLEAN/BOOL/BIT | `:checkbox` |
| BLOB/BYTEA/BINARY | `:file` |
| columna `x_id` con FK | `:fk` (con `:fk-field` del display) |
| FK con `ON DELETE CASCADE` | `:hidden` (subgrid "poseído") |

## 8. Ejemplos ejecutables por tipo y opción

Los siguientes snippets son campos válidos para `:fields` de cualquier entidad. Combínalos según tu tabla.

### 8.1 Texto, email y contraseña

```clojure
{:id :nombre :label "Nombre" :type :text :required? true
 :placeholder "Nombre completo..." :hidden-in-grid? false}

{:id :email :label "Correo" :type :email :required? true
 :validation :mi.app.hooks.usuarios/email-unico}

{:id :password :label "Contraseña" :type :password :required? true
 :validation :mi.app.hooks.usuarios/password-strong}
```

### 8.2 Fecha, hora y fecha-hora

```clojure
{:id :fecha :label "Fecha" :type :date :required? true}
{:id :hora :label "Hora" :type :time}
{:id :creado_en :label "Creado" :type :datetime :hidden-in-form? true}
```

### 8.3 Números y decimales

```clojure
{:id :cantidad :label "Cantidad" :type :number :required? true
 :validation :mi.app.hooks.inventario/cantidad-positiva}

{:id :precio :label "Precio" :type :decimal :required? true
 :value 0.00}
```

### 8.4 Select, radio y checkbox

```clojure
{:id :estado :label "Estado" :type :select :required? true
 :options [{:value "pendiente" :label "Pendiente"}
           {:value "pagado" :label "Pagado" :id "pedidos-pagado"}]}

{:id :prioridad :label "Prioridad" :type :radio
 :options [{:value "baja" :label "Baja" :id "t-baja"}
           {:value "alta" :label "Alta" :id "t-alta"}]}

{:id :activo :label "Activo" :type :checkbox
 :options [{:value true :label "Sí"} {:value false :label "No"}]}
```

### 8.5 Textarea y archivos

```clojure
{:id :descripcion :label "Descripción" :type :textarea
 :placeholder "Descripción del producto..."}

{:id :foto :label "Foto" :type :file}
{:id :manual :label "Manual" :type :pdf}
{:id :contrato :label "Contrato" :type :document}
```

### 8.6 Hidden y computed

```clojure
{:id :id :label "Id" :type :hidden}

{:id :total :label "Total" :type :computed
 :compute-fn :mi.app.hooks.pedidos/calcular-total}
```

### 8.7 Foreign key con opciones avanzadas

```clojure
{:id :producto_id
 :label "Producto"
 :type :fk
 :fk :productos
 :fk-field [:nombre :stock]
 :fk-header ["Producto" "Stock"]
 :fk-can-create? true
 :fk-parent :categoria_id
 :fk-options-fn :mi.app.hooks.movimientos/get-options
 :fk-sort [:nombre]
 :required? true
 :hidden-in-grid? true}
```

### 8.8 Visibilidad y valores por defecto

```clojure
{:id :notas :label "Notas" :type :text
 :value "Sin notas"
 :hidden-in-form? true}

{:id :creado_por :label "Creado por" :type :text
 :grid-only? true}
```

### 8.9 Validación custom (contrato de retorno)

```clojure
(defn cantidad-positiva [value data]
  (let [n (try (Integer/parseInt (str value)) (catch Exception _ nil))]
    (cond
      (str/blank? (str value)) true
      (or (nil? n) (<= n 0)) "La cantidad debe ser un número positivo"
      :else true)))
```

### 8.10 Claves sin efecto en el render automático

No configures `:min`, `:max`, `:step`, `:pattern` ni `:maxlength` en el EDN: el motor no las propaga. Si necesitas validación de rango, usa `:validation`. El único caso vivo es `step="0.01"` fijo para `:decimal`.