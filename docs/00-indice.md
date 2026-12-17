# CGEN — Referencia Técnica (para proyectos generados)

> **Para:** Desarrolladores que trabajan en un proyecto generado con CGEN.
> **Nota:** Los **tutoriales para usuarios de `re.jar`** están en `../../docs/` (raíz del repo).

---

## Guía de lectura (para equipo de desarrollo)

| Orden | Documento | Qué entenderás |
|:-----:|-----------|----------------|
| 1 | [`01-arquitectura.md`](01-arquitectura.md) | Cómo encaja cada pieza: proyecto, EDN, motor, BD |
| 2 | [`02-entidades.md`](02-entidades.md) | Cómo se configura una pantalla CRUD completa |
| 3 | [`03-campos.md`](03-campos.md) | Los 18 tipos de campo y sus opciones |
| 4 | [`04-campos-fk.md`](04-campos-fk.md) | Relaciones entre tablas (selects poblados, headers alineados) |
| 5 | [`05-subgrids.md`](05-subgrids.md) | Subgrids en el formulario padre (1:1, 1:N, N:M) |
| 6 | [`06-hooks.md`](06-hooks.md) | Lógica personalizada en el ciclo de vida |
| 7 | [`13-cli-comandos.md`](13-cli-comandos.md) | Los comandos que usarás 100 veces |
| 8 | El resto | Bajo demanda (seguridad, i18n, menú, subgrids, scaffold…) |

---

## 📚 Tutoriales para usuarios de `re.jar` (en `../../docs/`)

| Tutorial | Qué logra |
|----------|-----------|
| [`18-tutorial-quickstart.md`](../../docs/18-tutorial-quickstart.md) | **Tu primera app en 10 min** (demo) |
| [`19-tutorial-inventario-manual.md`](../../docs/19-tutorial-inventario-manual.md) | **Inventario manual:** migraciones, entidades EDN y hooks desde un proyecto en blanco |
| [`16-tutorial-inventario.md`](../../docs/16-tutorial-inventario.md) | **Sistema de Inventario generado con IA:** revisar y ajustar el esquema propuesto |
| [`17-tutorial-dashboard-reportes.md`](../../docs/17-tutorial-dashboard-reportes.md) | **Dashboard & Reportes** (KPIs, gráficos, export, cron) |

---

## Índice completo (referencia técnica)

| Documento | Contenido |
|-----------|-----------|
| [`00-indice.md`](00-indice.md) | Este índice + guía de lectura |
| [`01-arquitectura.md`](01-arquitectura.md) | Capas, flujo de petición, ciclo de vida de la config |
| [`02-entidades.md`](02-entidades.md) | Referencia de configuración de entidad (`:entity`, `:table`, `:queries`, `:actions`, `:rights`…) |
| [`03-campos.md`](03-campos.md) | Tipos de campo, opciones comunes, validación, visibilidad |
| [`04-campos-fk.md`](04-campos-fk.md) | Todas las opciones FK: `:fk`, `:fk-field`, `:fk-header`, `:fk-separator`, dependientes… |
| [`05-subgrids.md`](05-subgrids.md) | Subgrids en el formulario padre (1:1, 1:N, N:M) |
| [`06-hooks.md`](06-hooks.md) | Los 6 hooks de ciclo de vida, firmas exactas, ejemplos |
| [`07-menu.md`](07-menu.md) | Menú automático por categoría + personalización manual |
| [`08-rutas.md`](08-rutas.md) | Rutas del motor, públicas, protegidas, API FK, TabGrid |
| [`09-dashboard-reportes.md`](09-dashboard-reportes.md) | Dashboard, reportes, exportación CSV/PDF |
| [`10-seguridad.md`](10-seguridad.md) | Login, roles, sesión, cabeceras, códigos de error SQL |
| [`11-i18n.md`](11-i18n.md) | Idiomas, traducción, lint de claves |
| [`12-migraciones.md`](12-migraciones.md) | Migraciones SQL, conexiones, conversión, copia de datos |
| [`13-cli-comandos.md`](13-cli-comandos.md) | Aliases `lein` (proyecto + framework) y variables de entorno |
| [`14-scaffold.md`](14-scaffold.md) | Generar entidades desde la BD (CLI y modo IA) |
| [`15-glosario.md`](15-glosario.md) | Glosario junior y FAQ |