# 07 — Menú de navegación

> **Fuente canónica:** `src/re/engine/menu.clj` (automático) y `src/re/menu.clj` (manual).

El menú se arma en dos capas: **automática** (desde los `.edn`) + **manual** (`src/<app>/menu.clj`).

## 1. Menú automático (desde las entidades)

Por cada entidad con `:menu-hidden` ≠ true, el motor crea un enlace `/admin/<entidad>` dentro de su `:menu-category`. Claves relevantes (ver [02-entidades.md](02-entidades.md) sección 3):

- `:menu-category` → desplegable (default `:admin` → etiqueta i18n `:menu/admin`).
- `:menu-order` (default `999`) → posición del enlace.
- `:menu-category-order` / `:menu-category-label` / `:menu-category-icon` → el desplegable.
- `:menu-icon` / `:dropdown-icon` → icono del enlace.
- `:rights` → filtra por nivel del usuario.

`category->label` capitaliza la clave como etiqueta por defecto y `normalize-category-key` convierte a slug. `GET /admin/reload-config` ejecuta `config/reload-all!` (limpia la caché de configuración y recarga los `.edn`); el menú se genera en cada petición (`get-menu-config`), así que no hay nada que refrescar — `refresh-menu!` solo devuelve `get-menu-config`, **no tiene llamadores reales** (solo en un `comment`).

## 2. Menú manual — `src/<app>/menu.clj`

Cuatro puntos de personalización:

| Def | Qué hace |
|-----|----------|
| `custom-nav-links` | Enlaces sueltos (sin desplegable): páginas sin entidad, dashboards, URLs externas. |
| `custom-dropdowns` | Desplegables completamente nuevos (mapa por clave de categoría). |
| `custom-dropdown-items` | **Añade** ítems al final de un desplegable existente (auto o custom). |
| `custom-dropdown-overrides` | **Reemplaza** los ítems de un desplegable existente (descarta los automáticos; `[]` borra el desplegable completo; categoría inexistente crea uno mínimo al final). |

### Formato de un enlace (vale para los 4)

```
["/ruta" "Etiqueta" derechos orden icono]
```

| Forma | Ejemplo |
|-------|---------|
| `[href label]` | `["/" "HOME"]` |
| `[href label rights]` | `["/dashboard" "DASHBOARD" "U"]` |
| `[href label rights order]` | `["/about" "Acerca" nil 5]` |
| `[href label rights order icon]` | `["/dashboard" "DASHBOARD" "U" 10 "bi bi-speedometer2"]` |
| `[href label icon]` | `["/help" "Ayuda" "bi bi-info-circle"]` |

**El icono va siempre al final** cuando hay derechos/orden. Derechos: `"U"` = Users+, `"A"` = Admins+, `nil` = todos. Orden menor aparece primero (default `0`).

⚠️ El **3.er elemento son los derechos**, nunca el orden: `["/about" "Acerca" 5]` se interpreta como `:rights [5]` con `:order 0` (el parseador solo detecta orden en 4.ª posición). Para ordenar sin derechos, pon `nil` de derechos.

### Ejemplos

```clojure
;; Enlaces sueltos
(def custom-nav-links
  [["/"          :nav/home nil 0 "bi bi-house"]
   ["/panel"     "PANEL"    "U"  5 "bi bi-speedometer2"]
   ["/dashboard" "DASHBOARD" "U" 10 "bi bi-speedometer2"]])

;; Desplegable nuevo
(def custom-dropdowns
  {:Reports
   {:id "navdrop-reports"
    :data-id "Reports"
    :label "Reportes"
    :order 30
    :icon "bi bi-printer"
    :items [["/reportes/libros" "Libros" "U" 10 "bi bi-book"]
            ["/reportes/miembros" "Miembros" "U" 20 "bi bi-people"]]}})

;; Añadir a un desplegable existente
(def custom-dropdown-items
  {:Users [["/home/temp-password" :nav/tp "A" 10 "bi bi-file-text"]]})

;; Reemplazar un desplegable automático
(def custom-dropdown-overrides
  {:Inventory [["/inventario/dashboard" "Dashboard Inventario" "U" 10 "bi bi-speedometer2"]]})
```

> ⚠️ Si el label es `:keyword`, se traduce con i18n (ver [11-i18n.md](11-i18n.md)).

## 3. Flujo de construcción

```
automático (entity -> categorías -> items)
   + custom-nav-links (se mezclan y ordenan por :order)
   + custom-dropdowns (merge)
   + custom-dropdown-items (append)
   + custom-dropdown-overrides (reemplazo)
   → get-menu-config → render en layout.clj
```

## 4. Layout

- `menus-private` (nivel U/A/S), `menus-public`, `menus-none` — según el usuario (`ok`: >0 / 0 / -1).
- Selector de idioma (`GET /set-language/<locale>`) y switcher de tema en el navbar: la lista es **fija en `layout.clj`** (`theme-options`); la clave `:ui :themes` del app-config **no se lee**.
- Persistencia del enlace activo en `localStorage` (`active-link`);
- Breadcrumb automático.
- El Service Worker (`/sw.js`) cachea assets estáticos (sube la constante `CACHE` al cambiar cualquier asset).