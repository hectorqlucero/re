(ns re.menu
  "Menu configuration - auto-generated from entity configs with manual overrides"
  (:require
   [re.engine.menu :as auto-menu]
   [clojure.pprint :as pp]
   [clojure.string :as str]))

;; Custom navigation links (non-dropdown, not entity-based).
;; These are standalone pages — they have no backing entity.
;; Format: ["/path" "Label" rights order icon]
;;   - rights (optional): "U" = Users+, "A" = Admins only, nil = everyone
;;   - order  (optional): lower number = appears first (default: 0)
;;   - icon   (optional): Bootstrap icon class string, e.g. "bi bi-house"
;;
;; Icon position: when rights/order are present, ALWAYS put the icon last
;; (["/path" "Label" "Rights" order "bi bi-..."]). The icon is only auto-detected
;; in the last optional slot, or when it is the only optional element.
;; Examples:
;;   ["/dashboard" "DASHBOARD" "U" 10 "bi bi-speedometer2"]
;;   ["/admin"     "ADMIN"     "A" 20]
;;   ["/settings"  "SETTINGS"  nil 30]
;;   ["/home"      "HOME"]
;;   ["/help"      "HELP"      "bi bi-info-circle"]
;;   ["/settings"  "SETTINGS" "U" 30 "bi bi-gear"]
(def custom-nav-links
  "Custom navigation links (non-dropdown, not entity-based)"
  [["/" :nav/home nil 0 "bi bi-house"]
   ["/panel" "PANEL" "U" 5 "bi bi-speedometer2"]
   ["/dashboard" "DASHBOARD" "U" 10 "bi bi-speedometer2"]])

;; Custom dropdown menus (not entity-based).
;; Use :order on the dropdown itself to control its position among other dropdowns.
;; Each item in :items follows the nav-link format: ["/path" "Label" "Rights" order icon]
;; Format: {Key {:id "unique-id" :data-id "key" :label "Display" :order N :items [[...]]}}
;; Example:
;;   {:Reports
;;    {:id "navdrop3"
;;     :data-id "Reports"
;;     :label "Reportes"
;;     :order 40
;;     :icon "bi bi-printer"
;;     :items [["/reports/re" "Contactos"  "U" 10 "bi bi-people"]
;;             ["/reports/users" "Usuarios" "A" 50 "bi bi-people"]]}}
;; Notice the order in items... It orders the dropdown items
(def custom-dropdowns
  "Custom dropdown menus (not entity-based)"
  {:Reports
   {:id "navdrop-reports"
    :data-id "Reports"
    :label "Reportes"
    :order 30
    :icon "bi bi-printer"
    :items [["/reports/propiedades" "Propiedades" "U" 10 "bi bi-house"]
            ["/reports/clientes" "Clientes" "U" 15 "bi bi-people"]
            ["/reports/citas" "Citas" "U" 20 "bi bi-calendar2-week"]
            ["/reports/ofertas" "Ofertas" "U" 25 "bi bi-tags"]
            ["/reports/contratos" "Contratos" "U" 30 "bi bi-file-earmark-text"]
            ["/reports/pagos" "Pagos" "U" 35 "bi bi-cash-coin"]
            ["/reports/audit-log" "Auditoría" "U" 40 "bi bi-journal-text"]
            ["/reports/users" "Usuarios" "A" 50 "bi bi-people"]]}})

(def custom-dropdown-items
  "Extra items to append to existing dropdowns (auto-generated or custom).
   Maps a category keyword to items in [href label rights order icon] format.
   Example:
   {:Users [[\"/users/report\" \"User Report\" \"A\" 30 \"bi bi-file-text\"]]}"
  {:Users [["/home/temp-password" :nav/tp "A" 10 "bi bi-file-text"]]})

;; Use custom-dropdown-overrides (below) to REPLACE a dropdown's items instead
;; of appending — e.g. drop the auto-generated entity item from a :menu-category
;; dropdown and put your own dashboard-style link(s) in its place.
(def custom-dropdown-overrides
  "Replace the items of an existing dropdown (auto-generated from an entity's
   :menu-category, or declared in custom-dropdowns). Maps a category keyword to
   replacement items in [href label rights order icon] format.

   The original (auto-generated) items of that category are discarded; the
   category's label, icon and order are kept (they come from the entity EDN or
   from custom-dropdowns). Declaring an empty list [] removes the dropdown
   entirely. If the category doesn't exist, a minimal dropdown is created
   (sorted last).

   Example — keep the 'Inventory' dropdown but replace its entity item with a
   dashboard link:
   {:Inventory [[\"/inventario/dashboard\" \"Dashboard Inventario\" \"U\" 10 \"bi bi-speedometer2\"]]}"
  {})

(defn ^:private parse-custom-menu-item
  "Parses a custom nav link or dropdown item vector.
   Supported forms:
     [href label]
     [href label rights]
     [href label rights order]
     [href label rights order icon]
     [href label rights icon]
     [href label icon]
   The icon is auto-detected when it is the only optional element ([href label
   icon]), when it immediately follows rights ([href label rights icon]), or in
   last position ([href label rights order icon]). When rights/order are
   present, keep the icon LAST — e.g. [\"/dashboard\" \"DASHBOARD\" \"U\" 10
   \"bi bi-speedometer2\"]. A vector like [href label icon rights order] is NOT
   supported and ignores everything after the icon."
  [[href label & rest]]
  (let [[rights order icon] rest
        [rights order icon]
        (cond
          (and rights (string? rights) (str/starts-with? rights "bi "))
          [nil 0 rights]

          (and order (string? order) (str/starts-with? order "bi "))
          [rights 0 order]

          :else
          [rights order icon])]
    {:href href
     :label label
     :rights (when rights (vector rights))
     :order (or order 0)
     :icon icon}))

;; Convert custom nav links to auto-menu format
(defn ^:private format-custom-nav-link
  [link]
  (parse-custom-menu-item link))

;; Convert all custom nav links to auto-menu format
(defn ^:private format-custom-nav-links
  [links]
  (map format-custom-nav-link links))

;; Combine and sort nav links by order (lowest first)
(defn ^:private combine-and-sort-nav-links
  [auto-links custom-links]
  (sort-by :order (concat auto-links custom-links)))

;; Convert custom dropdown items to auto-menu format
;; Format: ["/path" "Label" "Rights" order icon]
;; Examples:
;;   ["/reports" "Reportes" "U" 10]
;;   ["/users" "Usuarios" "A" 20 "bi bi-people"]
(defn ^:private format-custom-dropdown-item
  [item]
  (parse-custom-menu-item item))

;; Convert all items in a custom dropdown to auto-menu format
(defn ^:private format-custom-dropdown-items
  [items]
  (map format-custom-dropdown-item items))

;; Convert a custom dropdown to auto-menu format
(defn ^:private format-custom-dropdown
  [dropdown]
  (update dropdown :items format-custom-dropdown-items))

;; Convert all custom dropdowns to auto-menu format
(defn ^:private format-custom-dropdowns
  [dropdowns-map]
  (into {} (map (fn [[k v]] [k (format-custom-dropdown v)])
                dropdowns-map)))

;; Replace (or remove) the items of dropdowns listed in override-map.
;; An empty override list removes the dropdown; a missing category with items
;; creates a minimal dropdown sorted last.
(defn apply-dropdown-overrides
  [dropdowns override-map]
  (reduce-kv
   (fn [acc k items]
     (let [parsed (map format-custom-dropdown-item items)]
       (if (seq parsed)
         (if-let [existing (get acc k)]
           (assoc acc k (assoc existing :items parsed))
           (assoc acc k {:id (str "navdrop-" (name k))
                         :data-id (name k)
                         :label (name k)
                         :order 999
                         :items parsed}))
         (dissoc acc k))))
   dropdowns
   override-map))

(defn ^:private parse-meta-args
  "Parse optional rights/icon metadata from a menu vector.
   Supports [href label rights icon] and [href label icon] forms."
  [[href label & rest]]
  (let [[rights icon] rest
        [rights icon] (if (and rights (string? rights) (str/starts-with? rights "bi "))
                        [nil rights]
                        [rights icon])]
    {:href href
     :label label
     :rights (when rights (vector rights))
     :icon (when (string? icon) icon)
     :order 999}))

;; Convert a menu-item map back to the vector format layout.clj expects
(defn ^:private map->vec
  [{:keys [href label rights icon]}]
  (cond
    (and (seq rights) icon) [href label (first rights) icon]
    icon [href label icon]
    (seq rights) [href label (first rights)]
    :else [href label]))

;; Main function to get the complete menu configuration
(defn get-menu-config
  "Returns the complete menu configuration with custom overrides"
  []
  (let [auto-config (auto-menu/get-menu-config)
        ; Process custom nav links
        formatted-custom-nav-links (format-custom-nav-links custom-nav-links)
        ; Convert auto-generated nav-links from vectors to maps for consistent sorting
        auto-nav-links-as-maps (map parse-meta-args (:nav-links auto-config))
        ; Combine and sort all nav links by order
        sorted-nav-links (combine-and-sort-nav-links auto-nav-links-as-maps formatted-custom-nav-links)
        ; Process custom dropdowns
        formatted-custom-dropdowns (format-custom-dropdowns custom-dropdowns)
        ; Convert auto-generated dropdown items to maps for consistent sorting.
        ; Uses parse-custom-menu-item (not parse-meta-args) because format-menu-item
        ; now always emits [href title rights-or-nil order icon?] — the same format
        ; as custom items — so the order field is correctly recovered.
        auto-dropdown-items-as-maps (fn [dropdown-config]
                                      (update dropdown-config :items
                                              (fn [items]
                                                (map parse-custom-menu-item items))))
        ; Apply conversion to all auto-generated dropdowns
        auto-dropdowns-as-maps (into {} (map (fn [[category-key dropdown-config]]
                                               [category-key (auto-dropdown-items-as-maps dropdown-config)])
                                             (:dropdowns auto-config)))
        ; Combine all dropdowns
        combined-dropdowns (merge auto-dropdowns-as-maps formatted-custom-dropdowns)
        ; Merge custom dropdown items into existing dropdowns
        combined-with-extra-items (reduce-kv
                                   (fn [acc k items]
                                     (if (contains? acc k)
                                       (update acc k update :items
                                               #(concat % (map format-custom-dropdown-item items)))
                                       acc))
                                   combined-dropdowns
                                   custom-dropdown-items)
        ; Apply custom-dropdown-overrides: replace/remove the items of the
        ; dropdowns declared there (final word over auto + appended items)
        overridden-dropdowns (apply-dropdown-overrides combined-with-extra-items
                                                       custom-dropdown-overrides)
        ; Sort dropdowns by :order, then sort items within each and convert back to vectors
        sorted-dropdowns (->> overridden-dropdowns
                              (sort-by (fn [[_ cfg]] (or (:order cfg) 999)))
                              (map (fn [[category dropdown-config]]
                                     [category (update dropdown-config :items
                                                       (fn [items]
                                                         (map map->vec (sort-by :order items))))])))]
    {:nav-links (map map->vec sorted-nav-links)
     :dropdowns sorted-dropdowns}))

(comment
  ;; Test menu generation
  (pp/pprint (get-menu-config))

  ;; Force menu refresh (useful during development)
  (auto-menu/refresh-menu!))
