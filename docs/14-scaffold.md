# 14 — Scaffold de entidades

> **Fuente canónica:** `src/re/engine/scaffold.clj`, `src/re/engine/schema.clj`.

El **scaffold** es la fábrica de entidades: lee la estructura real de una tabla (de la BD o de las migraciones) y genera `resources/entities/<tabla>.edn` + un stub de hooks. Es la herramienta que convierte "tengo una tabla SQL" en "tengo una pantalla CRUD configurada".

## 1. Uso básico

```bash
lein scaffold libros                        # una tabla
lein scaffold libros miembro_contactos      # varias (un JVM)
lein scaffold --all                         # todas las tablas no-sistema
lein scaffold --all --exclude sessions,schema_migrations
lein scaffold libros --force                # sobrescribir config existente
lein scaffold libros --no-hooks             # sin stub de hooks
lein scaffold libros --offline              # desde el DDL de las migraciones (sin BD)
lein scaffold libros --rights [A S] --title "Libros" --conn :localdb
```

## 2. Qué genera

- **`resources/entities/<tabla>.edn`** — config CRUD completa (fields, FKs, subgrids, queries cuando aplica).
- **Stub de hooks** en `src/<app>/hooks/<tabla>.clj` (salvo `--no-hooks`) + mapa `:hooks` conectado en el EDN.
- Auto-detección de: tipos de campo (ver tablas en [03-campos.md](03-campos.md)), campos de display para FKs, subgrids (`get-referencing-tables`, `junction-table?`, `classify-subgrid-relationship`), entidades `:hidden` (poseídas con ON DELETE CASCADE), relaciones 1:1/1:N/N:M. **PKs compuestas NO**: `scaffold.clj` nunca escribe `:primary-key` en el `.edn` — si tu tabla la tiene, decláralo a mano en el config.

### Quirks conocidos del proceso

- **Config sin `:actions`** → el generador emite `:actions {:new :edit :delete}` con valores vacíos → EDN inválido si importas con `read-string` estricto. Define `:actions {:new true :edit true :delete true}` en el config **antes** de re-generar. (Quirk pre-existente, no del framework.)
- **`generate-edn-content` con `:actions` definido y hooks** → round-trip correcto (test `generate-edn-content-round-trips-fk-header`).
- Para tablas de **join** (N:M) se genera una entidad pivote con 2 FKs + subgrid N:M en ambas direcciones.
- **Rescaffold**: por defecto **fusiona** con lo existente (`merge-subgrid-configs` conserva customizaciones del usuario — relationship-type, related-fk — y `format-field` preserva claves nuevas como `:fk-header`); con `--force` **sobrescribe por completo** (`write-entity-config` → op `:overwritten`).

## 3. Modo `--ai` (hooks con IA local)

```bash
lein scaffold libros --ai
lein scaffold --all --ai --force
lein scaffold --stats
```

1. Construye el **grafo FK** de las tablas.
2. Ollama (default `qwen2.5-coder:7b`, `--model` para otro) propone hooks de comportamiento **cross-table** (p.ej. poblar una columna de la tabla padre al guardar la hija).
3. **Te los muestra y te pide confirmación** — siempre (la ruta IA nunca escribe código cross-table sin confirmar; `--force` aplica sin preguntar). `--interactive` solo añade una confirmación extra cuando existe un **hook previo** que se sobrescribiría (incluso con `--force`).
4. Los hooks confirmados se **aprenden** (`learning/scaffold-outcomes.jsonl`) y se re-utilizan en futuras ejecuciones.
5. Heurísticas incluidas por nombre de columna: `:password-col` (hash con buddy), `:slug-col`/`:slug-source` (slugify en before-save), `:token-col` (UUID). Todos en `cond->` defensivo que solo rellena vacíos.

## 4. El flujo completo recomendado

```bash
# 1. Escribir/ajustar la migración SQL
# 2. Aplicarla
lein migrate
# 3. Generar la entidad desde la tabla real
lein scaffold categorias
lein scaffold productos
# 4. Revisar los .edn generados (labels, opciones, menú)
# 5. Correr la app
lein with-profile dev run
```

> Con `--offline` el paso 2 se puede saltar: el scaffold lee el DDL de `resources/migrations/*.up.sql` sin necesitar una BD live (útil en CI o antes de crear la BD).