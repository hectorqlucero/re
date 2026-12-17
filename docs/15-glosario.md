# 15 — Glosario junior y preguntas frecuentes

## Glosario

| Término | Qué significa |
|---------|---------------|
| **CRUD** | Create, Read, Update, Delete — crear, leer, editar, borrar |
| **Entidad** | Un archivo `resources/entities/<nombre>.edn` que describe una pantalla sobre una tabla |
| **Field / Campo** | Un mapa dentro de `:fields`: define una columna de la grilla y un input del formulario |
| **FK (Foreign Key)** | Columna que apunta a otra tabla (`producto_id` → `productos`) |
| **EDN** | Formato de datos de Clojure (listas, mapas, keywords). Los `.edn` de entidades se leen al vuelo |
| **Keyword** | En EDN, `:algo` — un identificador (se usa como clave y como `:type`) |
| **Migración** | Archivo SQL con número (`NNN-...sqlite.up.sql`) que cambia el esquema en orden |
| **Scaffold** | Comando que **genera** la config de una entidad desde la estructura real de la tabla |
| **Hook** | Función que corre automáticamente antes/después de cargar, guardar o borrar |
| **Subgrid** | Tabla de registros relacionados dentro del formulario de un registro padre |
| **TabGrid** | Componente de grilla en pestañas que el motor usa para listados y subgrids |
| **RAG** | Recuperación de ejemplos verificados para mejorar las respuestas de la IA |
| **Ollama** | Servidor local de modelos de IA (`http://127.0.0.1:11434`) |
| **Rights** | Niveles de acceso (`U`=User, `A`=Admin, `S`=System) |

## Preguntas frecuentes (junior)

### ¿Necesito escribir código para un CRUD normal?
**No.** Escribes/revisas el `.edn` de la entidad y el motor lo convierte en pantallas. Solo escribes código para hooks, validaciones avanzadas o páginas nuevas (MVC).

### ¿Por qué mi `.edn` no hace lo que espero y no da error?
Porque `validate-config` está **desactivado** en runtime: las claves desconocidas se ignoran en silencio. Revisa **keywords exactos** (ej. `:required?` con `?`) y los nombres de tipos de [03-campos.md](03-campos.md).

### ¿Cuál es el flujo para añadir una tabla?
1. Escribe la migración `NNN-tabla.sqlite.up.sql` → `lein migrate`
2. `lein scaffold tabla`
3. Revisa el `.edn`, corre la app y recarga.

### ¿Cómo muestro un campo de otra tabla en la grilla?
Con un JOIN en `:queries :list` **y declarando la columna companion en `:fields`** (p. ej. `categoria_nombre` con `:grid-only? true` junto al FK) — el alias del JOIN por sí solo **no** se pinta en la grilla. Ver [02-entidades.md](02-entidades.md) §7.

### Mis passwords no funcionan después de cambiar algo
El framework guarda hashes con `buddy/buddy-hashers`. Si reintrodujiste la BD o copiaste datos, resiembra usuarios: `lein database localdb`.

### ¿Dónde está la BD?
SQLite por defecto: `db/<proyecto>.sqlite`. Con Multi-Conexión usa MySQL/PostgreSQL según `:connections` del app-config.

### ¿Cómo agrego un reporte/exportación?
Los reportes de entidad salen con `?export=csv`/`?export=pdf` (ver [09-dashboard-reportes.md](09-dashboard-reportes.md)). Reportes diseñados: `java -jar re.jar --reports --path <proyecto>`.

### ¿Cómo actualizo el framework dentro de mi proyecto?
`lein fw-upgrade` o, desde el producto, la opción "Actualizar framework" del menú (`upgrader.sh`). Estrategia: re-scaffold del framework + transplante del código propio (no se tocan tus `.edn`).

### ¿Dónde cambio el título/menú de una entidad?
`:title`, `:menu-category`, `:menu-order`, `:menu-icon` en el `.edn` (ver [02-entidades.md](02-entidades.md) §3 y [07-menu.md](07-menu.md)).

### La suite de tests del framework necesita BD
Sí: `db/` (gitignored, `.sqlite`) es **requerido** por la suite completa; sin él falla `SQLITE_CANTOPEN`. Corre `lein migrate` primero (estado pre-existente verificado).

## Dónde ir según tu duda

| Necesitas | Documento |
|-----------|-----------|
| Entender el flujo completo de una petición | [01-arquitectura.md](01-arquitectura.md) |
| Configurar una pantalla CRUD | [02-entidades.md](02-entidades.md) |
| Conocer los 18 tipos de campo | [03-campos.md](03-campos.md) |
| Hacer una relación entre tablas | [04-campos-fk.md](04-campos-fk.md) · [05-subgrids.md](05-subgrids.md) |
| Lógica al guardar/borrar | [06-hooks.md](06-hooks.md) |
| El menú | [07-menu.md](07-menu.md) |
| Seguridad / login / errores | [10-seguridad.md](10-seguridad.md) |
| Migraciones y BD | [12-migraciones.md](12-migraciones.md) |
| Comandos | [13-cli-comandos.md](13-cli-comandos.md) |
| Generar entidades desde la BD | [14-scaffold.md](14-scaffold.md) |