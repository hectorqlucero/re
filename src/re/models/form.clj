(ns re.models.form
  (:require
   [clojure.string :as str]
   [re.engine.config :as config]
   [re.i18n.core :as i18n]
   [re.web.csrf :refer [csrf-field]]))

(defn password-form
  "Renders a professional password change form with Bootstrap 5 styling"
  [title & {:keys [user-email email-readonly?]}]
  (list
   [:div.container.d-flex.justify-content-center.align-items-center
    {:style "min-height: 80vh;"}
     [:div.card.shadow-lg.w-100
      {:style "max-width: min(420px, calc(100vw - 2rem));"}
      [:div.card-header.bg-primary.text-white.text-center
       [:h4.mb-0.fw-bold title]]
      [:div.card-body.p-4
       [:form {:method "POST"
               :action "/change/password"
               :class "needs-validation"
               :novalidate true}
       (csrf-field)
       [:div.mb-3
        [:label.form-label.fw-semibold {:for "email"}
         [:i.bi.bi-envelope.me-2] (i18n/tr :form/email)]
        [:input.form-control.form-control-lg
         (merge
          {:id "email"
           :name "email"
           :type "email"
           :placeholder (i18n/tr :form/email)
           :required true
           :autocomplete "username"}
          (when user-email {:value user-email})
          (when email-readonly? {:readonly true}))]]
       [:div.mb-4
        [:label.form-label.fw-semibold {:for "password"}
         [:i.bi.bi-lock.me-2] (i18n/tr :form/password)]
        [:input.form-control.form-control-lg
         {:id "password"
          :name "password"
          :type "password"
          :placeholder (i18n/tr :form/password)
          :required true
          :autocomplete "new-password"}]]
       [:div.mb-4
        [:label.form-label.fw-semibold {:for "confirm-password"}
         [:i.bi.bi-lock.me-2] (i18n/tr :form/confirm-password)]
        [:input.form-control.form-control-lg
         {:id "confirm-password"
          :name "confirm-password"
          :type "password"
          :placeholder (i18n/tr :form/confirm-password)
          :required true
          :autocomplete "new-password"}]]
       [:div.d-flex.gap-2.justify-content-end.mt-4
        [:button.btn.btn-success.btn-lg.fw-semibold
         {:type "submit"}
         [:i.bi.bi-key.me-2] (i18n/tr :auth/change-password)]]]]]]))

(defn login-form
  "Renders a professional login form with Bootstrap 5 styling"
  [title href]
  (list
   [:div.container.d-flex.justify-content-center.align-items-center
    {:style "min-height: 80vh;"}
     [:div.card.shadow-lg.w-100
      {:style "max-width: min(420px, calc(100vw - 2rem));"}
     [:div.card-header.bg-primary.text-white.text-center
      [:h4.mb-0.fw-bold title]]
     [:div.card-body.p-4
      [:form {:method "POST"
              :action href
              :class "needs-validation"
              :novalidate true}
       (csrf-field)
       [:div.mb-3
        [:label.form-label.fw-semibold {:for "username"}
         [:i.bi.bi-person.me-2] (i18n/tr :form/email)]
        [:input.form-control.form-control-lg
         {:id "username"
          :name "username"
          :type "email"
          :required true
          :class "mandatory"
          :oninvalid (str "this.setCustomValidity('" (i18n/tr :validation/required {:field (i18n/tr :form/email)}) "')")
          :oninput "this.setCustomValidity('')"
          :placeholder (i18n/tr :form/email)
          :autocomplete "username"}]]
       [:div.mb-4
        [:label.form-label.fw-semibold {:for "password"}
         [:i.bi.bi-lock.me-2] (i18n/tr :form/password)]
        [:input.form-control.form-control-lg
         {:id "password"
          :name "password"
          :required true
          :class "mandatory"
          :oninvalid (str "this.setCustomValidity('" (i18n/tr :validation/required {:field (i18n/tr :form/password)}) "')")
          :oninput "this.setCustomValidity('')"
          :placeholder (i18n/tr :form/password)
          :type "password"
          :autocomplete "current-password"}]]
       [:div.text-center.mb-3
        [:a.small.text-decoration-none {:href "/home/forgot-password"}
         (i18n/tr :auth/forgot-password)]]
       [:div.d-flex.gap-2.justify-content-end.mt-4
        [:button.btn.btn-success.btn-lg.fw-semibold
         {:type "submit"}
         [:i.bi.bi-box-arrow-in-right.me-2] (i18n/tr :auth/login)]]]]]]))

(defn build-field
  "Creates a professional form field with Bootstrap 5 styling and correct HTML5/Bootstrap5 field type rendering.
   Args: {:label string :type string :id string :name string :placeholder string :required bool :error string :value string :options vector (for select/radio) :step :min :max :multiple :readonly :disabled :pattern string :autocomplete string :accept string :autofocus bool :checked bool :size int :maxlength int :minlength int :list string :inputmode string :spellcheck bool :form string :dirname string :tabindex int :aria-label string :aria-describedby string ...}"
  [args]
  (let [type (:type args)
        my-class (str "form-control form-control-lg" (when (= (:required args) true) " mandatory"))
        base-style "transition: all 0.3s ease; border-radius: 8px; background-color: #f8fafc;"
        label-el [:label.form-label.fw-semibold {:for (:name args)}
                  (:label args)
                  (when (= (:required args) true)
                    [:span.text-danger.ms-1 "*"])]]
    (cond
      ;; Support for hidden fields
      (= type "hidden")
      [:input (merge {:type "hidden"
                      :id (:id args)
                      :name (:name args)
                      :value (:value args)}
                     (select-keys args [:autocomplete :form :dirname :tabindex :aria-label :aria-describedby]))]

      (= type "select")
      (let [fk-parent (:fk-parent args)
            fk-can-create (:fk-can-create args)
            fk-entity (:fk-entity args)
            fk-form-fields (:fk-form-fields args)
            fk-aligned? (:fk-aligned? args)
            select-id (name (:id args))
            value-str (str (:value args))
            ;; Data attributes for fk selects (only if fk-entity is present)
            data-attrs (when fk-entity
                         (let [base (merge {:data-fk-entity (name fk-entity)
                                            :data-fk-field (some-> (:fk-field-id args) name)
                                            :data-fk-current-value value-str}
                                           (when (:fk-dependent-fields args)
                                             {:data-fk-dependent-fields (str/join "," (map name (:fk-dependent-fields args)))})
                                           (when (:fk-options-fn args)
                                             {:data-fk-options-fn (config/fn-ref->string (:fk-options-fn args))})
                                           (when fk-form-fields
                                             {:data-fk-form-fields (str/join "," (map name fk-form-fields))})
                                           (when (:fk-separator args)
                                             {:data-fk-separator (:fk-separator args)}))]
                           (if fk-parent
                             (assoc base :data-fk-parent (name fk-parent))
                             base)))
            opts (:options args)
            ;; Option maps with the non-selectable header carry the column labels
            header-cells (some #(when (and (:header %) (sequential? (:cells %))) (:cells %)) opts)
            ncols (count (or header-cells (:fk-cols args) [1]))
            sep (or (:fk-separator args) " — ")
            ;; Label shown on the trigger for the currently selected value
            selected-opt (some #(when (= value-str (str (:value %))) %) opts)
            selected-label (if (and selected-opt (sequential? (:cells selected-opt)))
                             (str/join sep (:cells selected-opt))
                             (:label selected-opt))
            option-cols (fn [opt]
                          (if (sequential? (:cells opt))
                            (:cells opt)
                            [(:label opt)]))
            disabled? (boolean (or (:disabled args) (:readonly args)))]
        (if (and fk-entity fk-aligned?)
          ;; Professional table dropdown component (only for :fk-header composites)
          [:div.mb-3
           label-el
           [:div.input-group
            [:div.fk-table-select.form-select.form-select-lg
             (merge {:id select-id
                     :data-fk-select "true"
                     :tabindex "0"
                     :aria-haspopup "listbox"}
                    data-attrs
                    (when disabled? {:data-fk-disabled "true"}))
             [:input.fk-table-select-hidden {:type "hidden"
                                             :name (:name args)
                                             :value value-str
                                             :required (:required args)}]
             [:button.fk-table-select-toggle
              (merge {:type "button"
                      :aria-haspopup "listbox"}
                     (when disabled? {:disabled "disabled"}))
              [:span.fk-table-select-value selected-label]
              [:i.bi.bi-chevron-down.fk-table-select-caret]]
             [:div.fk-table-select-menu
              [:table.table.table-sm.table-hover.fk-table-select-table.mb-0
               (when header-cells
                 [:thead
                  [:tr (for [h header-cells] [:th.fk-table-select-th h])]])
               [:tbody
                (for [opt opts
                      :when (and (not (= "" (str (:value opt))))
                                 (not (and (:header opt)
                                           (= "__fk_header__" (str (:value opt))))))]
                  [:tr.fk-table-select-row
                   {:data-fk-value (str (:value opt))
                    :role "option"
                    :class (when (= value-str (str (:value opt))) "active")}
                   (mapcat (fn [cell] [[:td (str cell)]]) (option-cols opt))])]]]
             (when fk-can-create
               [:button.btn.btn-outline-success.btn-lg.fk-table-select-create
                (merge {:type "button"
                        :title "Agregar nuevo"
                        :onclick (format "showFkCreateModal('%s', '%s', '%s', this)" (name fk-entity) select-id (name (or fk-parent "")))}
                       (when fk-form-fields
                         {:data-fk-form-fields (str/join "," (map name fk-form-fields))}))
                [:i.bi.bi-plus-circle]])]]]
          ;; Standard select (backward compatible: no fk-header, or non-FK selects)
          (let [select-el [:select.form-select.form-select-lg
                           (merge
                            {:id (:id args)
                             :name (:name args)
                             :required (:required args)
                             :class (str "form-select form-select-lg" (when (= (:required args) true) " mandatory"))
                             :oninvalid (str "this.setCustomValidity('" (:error args) "')")
                             :oninput "this.setCustomValidity('')"
                             :multiple (:multiple args)
                             :disabled (if (:fk-aligned? args) (:disabled args) (:disabled args))
                             :readonly (:readonly args)
                             :autofocus (:autofocus args)
                             :size (:size args)
                             :tabindex (:tabindex args)
                             :aria-label (:aria-label args)
                             :aria-describedby (:aria-describedby args)}
                            data-attrs
                            (when (:fk-aligned? args)
                              {:style "font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;"})
                            (when (:value args) {:defaultValue (:value args)}))
                           (for [option opts]
                             [:option (merge
                                       {:value (:value option)
                                        :selected (if (= value-str (str (:value option))) true false)}
                                       (select-keys option [:disabled :label]))
                              (:label option)])]]
            (if fk-can-create
              ;; With add button
              [:div.mb-3
               label-el
               [:div.input-group
                select-el
                [:button.btn.btn-outline-success.btn-lg (merge {:type "button"
                                                                :title "Agregar nuevo"
                                                                :onclick (format "showFkCreateModal('%s', '%s', '%s', this)" (name fk-entity) select-id (name (or fk-parent "")))}
                                                               (when fk-form-fields
                                                                 {:data-fk-form-fields (str/join "," (map name fk-form-fields))}))
                 [:i.bi.bi-plus-circle]]]]
              ;; Standard select
              [:div.mb-3
               label-el
               select-el]))))

      (and (= type "checkbox") (empty? (:options args)))
      (let [checked-value (:checked-value args)
            name* (:name args)
            id* (or (:id args) name*)]
        [:div.mb-3
         [:div.form-check
          [:input.form-check-input
           (merge {:type "checkbox"
                   :id id*
                   :name name*
                   :checked (when checked-value
                              (= (str (:value args)) (str checked-value)))
                   :required (:required args)
                   :disabled (:disabled args)
                   :style "transform: scale(1.2);"}
                  (when checked-value {:value checked-value}))]
          [:label.form-check-label.fw-medium.ms-2
           {:for id*}
           (:label args)]]])

      (or (= type "radio") (= type "checkbox"))
      [:div.mb-3
       [:label.form-label.fw-semibold.d-block (:label args)]
       [:div.mt-2
        (for [option (:options args)]
          [:div.form-check.form-check-inline.me-4
           [:input.form-check-input
            (merge
             {:type type
              :id (:id option)
              :name (:name args)
              :value (:value option)
              :checked (when (= (str (:value args)) (str (:value option))) true)
              :required (:required args)
              :disabled (:disabled args)
              :readonly (:readonly args)
              :style "transform: scale(1.2); background-color: #f8fafc; border-radius: 8px;"
              :autofocus (:autofocus args)
              :tabindex (:tabindex args)
              :aria-label (:aria-label args)
              :aria-describedby (:aria-describedby args)
              :form (:form args)}
             (select-keys option [:pattern :min :max :step :autocomplete :spellcheck :form :dirname :list :inputmode :size :maxlength :minlength]))]
           [:label.form-check-label.fw-medium.ms-2
            {:for (:id option)}
            (:label option)]])]]

      (= type "textarea")
      [:div.mb-3
       label-el
       [:textarea
        (merge
         {:class my-class
          :id (:id args)
          :name (:name args)
          :rows (or (:rows args) 4)
          :placeholder (:placeholder args)
          :required (:required args)
          :oninvalid (str "this.setCustomValidity('" (:error args) "')")
          :oninput "this.setCustomValidity('')"
          :style (str base-style "resize: vertical;")
          :disabled (:disabled args)
          :readonly (:readonly args)
          :autofocus (:autofocus args)
          :tabindex (:tabindex args)
          :aria-label (:aria-label args)
          :aria-describedby (:aria-describedby args)
          :form (:form args)
          :maxlength (:maxlength args)
          :minlength (:minlength args)
          :spellcheck (:spellcheck args)
          :dirname (:dirname args)}
         (select-keys args [:autocomplete :inputmode :list]))
        (:value args)]]

      ;; All other HTML5 input types
      (or (= type "number") (= type "email") (= type "password") (= type "date") (= type "time")
          (= type "file") (= type "tel") (= type "url") (= type "color") (= type "range")
          (= type "search") (= type "datetime-local") (= type "month") (= type "week"))
      [:div.mb-3
       label-el
       [:input
        (merge
         {:type type
          :id (:id args)
          :name (:name args)
          :placeholder (:placeholder args)
          :value (:value args)
          :required (:required args)
          :class my-class
          :oninvalid (str "this.setCustomValidity('" (:error args) "')")
          :oninput "this.setCustomValidity('')"
          :step (:step args)
          :min (:min args)
          :max (:max args)
          :pattern (:pattern args)
          :autocomplete (:autocomplete args)
          :autofocus (:autofocus args)
          :disabled (:disabled args)
          :readonly (:readonly args)
          :tabindex (:tabindex args)
          :aria-label (:aria-label args)
          :aria-describedby (:aria-describedby args)
          :form (:form args)
          :dirname (:dirname args)
          :size (:size args)
          :maxlength (:maxlength args)
          :minlength (:minlength args)
          :list (:list args)
          :inputmode (:inputmode args)
          :accept (:accept args)
          :spellcheck (:spellcheck args)})]]

      :else
      [:div.mb-3
       label-el
       [:input
        (merge
         {:type (or type "text")
          :id (:id args)
          :name (:name args)
          :placeholder (:placeholder args)
          :value (:value args)
          :required (:required args)
          :class my-class
          :oninvalid (str "this.setCustomValidity('" (:error args) "')")
          :oninput "this.setCustomValidity('')"
          :disabled (:disabled args)
          :readonly (:readonly args)
          :pattern (:pattern args)
          :autocomplete (:autocomplete args)
          :autofocus (:autofocus args)
          :tabindex (:tabindex args)
          :aria-label (:aria-label args)
          :aria-describedby (:aria-describedby args)
          :form (:form args)
          :dirname (:dirname args)
          :size (:size args)
          :maxlength (:maxlength args)
          :minlength (:minlength args)
          :list (:list args)
          :inputmode (:inputmode args)
          :spellcheck (:spellcheck args)})]])))

(defn build-primary-input-button
  "Creates a primary styled input button
   Args: {:type string :value string}"
  [args]
  [:input.btn.btn-primary.btn-lg.fw-semibold.shadow-sm.rounded
   {:type (:type args)
    :value (or (:value args) (i18n/tr :form/submit))}])

(defn build-secondary-input-button
  "Creates a secondary styled input button
    Args: {:type string :value string}"
  [args]
  [:input.btn.btn-outline-secondary.btn-lg.fw-semibold.shadow-sm.rounded
   {:type (:type args)
    :value (or (:value args) (i18n/tr :form/cancel))}])

(defn build-primary-anchor-button
  "Creates a primary styled anchor button
   Args: {:label string :href string}"
  [args]
  [:a.btn.btn-primary.btn-lg.fw-semibold.shadow-sm.rounded
   {:type "button"
    :href (:href args)}
   (:label args)])

(defn build-secondary-anchor-button
  "Creates a secondary styled anchor button
   Args: {:label string :href string}"
  [args]
  [:a.btn.btn-outline-secondary.btn-lg.fw-semibold.shadow-sm.rounded
   {:type "button"
    :href (:href args)}
   (:label args)])

(defn build-form-buttons
  "Creates professional form buttons with Bootstrap 5 styling and HTML5 validation support.
   Args: {:cancel-url string, :view bool (optional)}"
  [& args]
  (let [args (first args)
        view (:view args)
        cancel-url (:cancel-url args)]
    (list
     [:div.form-actions
      (when-not (= view true)
        [:button.btn.btn-primary.btn-lg.fw-bold.shadow-sm.rounded
         {:type "submit"
          :onclick "if(this.form && !this.form.checkValidity()){this.form.reportValidity();return false;}"} ; HTML5 validation
         (i18n/tr :form/submit)])
      [:a.btn.btn-outline-secondary.btn-lg.fw-semibold.shadow-sm.rounded
       {:type "button"
        :href cancel-url}
       (i18n/tr :form/cancel)]])))

(defn form
  "Creates a professional form container with Bootstrap 5 styling and themed colors.
   If title is passed, it is rendered in the header. Handles HTML5 validation.
    If :bare is true, returns only the <form>...</form> for modal AJAX."
  ([href fields buttons] (form href fields buttons nil))
  ([href fields buttons title] (form href fields buttons title nil))
   ([href fields buttons title opts]
    (let [bare (:bare opts)]
     (if bare
       ;; Only the <form> for modal AJAX
       [:form {:method "POST"
               :enctype "multipart/form-data"
               :action href
               :class "needs-validation"
               :novalidate false}
        (csrf-field)
         fields
         [:div.d-flex.gap-2.justify-content-end.mt-4
         (cond
           (and (sequential? buttons) (not (vector? (first buttons))))
           (doall buttons)
           (sequential? buttons)
           (doall buttons)
           :else
           buttons)]]
        ;; Full card for standalone page
        (list
         [:div.d-flex.justify-content-center.align-items-center.w-100
          {:style "min-height: 45vh;"}
          [:div.card.shadow-lg.w-100.form-card
           {:style "max-width: min(540px, calc(100vw - 2rem));"}
          (when title
            [:div.card-header
             [:h4.mb-0.fw-bold.text-center title]])
          [:div.card-body.p-4
           [:form {:method "POST"
                   :enctype "multipart/form-data"
                   :action href
                   :class "needs-validation"
                   :novalidate true}
            (csrf-field)
             fields
             [:div.form-actions
             (cond
               (and (sequential? buttons) (not (vector? (first buttons))))
               (doall buttons)
               (sequential? buttons)
               (doall buttons)
               :else
               buttons)]]]]])))))

(comment
  ;; Standard text input (also the default when :type is omitted).
  (build-field {:label "Name"
                :type "text"
                :id "name"
                :name "name"
                :value "Ada"
                :placeholder "Full name"
                :required true})

  ;; Other generic HTML input types use the fallback input renderer.
  (build-field {:label "Search"
                :type "search"
                :id "q"
                :name "q"
                :value "inventory"
                :autocomplete "off"})
  (build-field {:label "Notes"
                :id "notes"
                :name "notes"
                :value "Optional notes"})
  (build-field {:label "Submit"
                :type "submit"
                :id "submit"
                :name "submit"
                :value "Save"})

  ;; Hidden fields render without a label wrapper.
  (build-field {:type "hidden"
                :id "record-id"
                :name "record-id"
                :value "42"})

  ;; Select options are maps with :value and :label.
  (build-field {:label "Status"
                :type "select"
                :id "status"
                :name "status"
                :value "active"
                :options [{:value "active" :label "Active"}
                          {:value "inactive" :label "Inactive"}]})

  ;; Dependent FK select: changing the parent select reloads the child options.
  ;; :fk-parent is both the parent form field name and the FK column filtered in
  ;; the referenced entity; :fk-dependent-fields names watched form fields.
  (build-field {:label "Region"
                :type "select"
                :id "region-id"
                :name "region-id"
                :value "north"
                :options [{:value "north" :label "North"}
                          {:value "south" :label "South"}]})
  (build-field {:label "Warehouse"
                :type "select"
                :id "warehouse-id"
                :name "warehouse-id"
                :value "3"
                :options [{:value "3" :label "North warehouse"}]
                :fk-entity :warehouses
                :fk-field-id :warehouse-id
                :fk-parent :region-id
                :fk-dependent-fields [:region-id]
                :fk-can-create true
                :fk-form-fields [:name :region-id]})

  ;; For additional filter inputs, list them as dependencies and provide an
  ;; options function; the built-in SQL filter uses only :fk-parent.
  (build-field {:label "Warehouse"
                :type "select"
                :id "warehouse-id"
                :name "warehouse-id"
                :options []
                :fk-entity :warehouses
                :fk-field-id :warehouse-id
                :fk-parent :region-id
                :fk-dependent-fields [:region-id :warehouse-type]
                :fk-options-fn :inv.hooks.warehouses/options-for-region})

  ;; A standalone checkbox uses :checked-value to compare against :value.
  (build-field {:label "Enabled"
                :type "checkbox"
                :id "enabled"
                :name "enabled"
                :value "1"
                :checked-value "1"})

  ;; Checkbox groups and radio groups use option maps with :id, :value, :label.
  (build-field {:label "Permissions"
                :type "checkbox"
                :name "permissions"
                :value "read"
                :options [{:id "permission-read" :value "read" :label "Read"}
                          {:id "permission-write" :value "write" :label "Write"}]})
  (build-field {:label "Priority"
                :type "radio"
                :name "priority"
                :value "normal"
                :options [{:id "priority-low" :value "low" :label "Low"}
                          {:id "priority-normal" :value "normal" :label "Normal"}]})

  ;; Textareas accept :rows (defaults to 4), :maxlength, and :minlength.
  (build-field {:label "Description"
                :type "textarea"
                :id "description"
                :name "description"
                :value "Details go here"
                :rows 5
                :maxlength 500})

  ;; Explicit HTML5 input types supported by build-field.
  (build-field {:label "Email" :type "email" :id "email" :name "email" :required true})
  (build-field {:label "Password" :type "password" :id "password" :name "password" :required true})
  (build-field {:label "Quantity" :type "number" :id "quantity" :name "quantity" :value "2" :min 0 :step 1})
  (build-field {:label "Start date" :type "date" :id "start-date" :name "start-date" :value "2026-10-24"})
  (build-field {:label "Start time" :type "time" :id "start-time" :name "start-time" :value "09:30"})
  (build-field {:label "Appointment" :type "datetime-local" :id "appointment" :name "appointment"})
  (build-field {:label "Month" :type "month" :id "month" :name "month"})
  (build-field {:label "Week" :type "week" :id "week" :name "week"})
  (build-field {:label "Telephone" :type "tel" :id "telephone" :name "telephone" :autocomplete "tel"})
  (build-field {:label "Website" :type "url" :id "website" :name "website"})
  (build-field {:label "Upload" :type "file" :id "upload" :name "upload" :accept ".pdf,image/*"})
  (build-field {:label "Color" :type "color" :id "color" :name "color" :value "#336699"})
  (build-field {:label "Volume" :type "range" :id "volume" :name "volume" :value "50" :min 0 :max 100 :step 5})

  ;; Shared optional attributes include :disabled, :readonly, :autofocus,
  ;; :pattern, :autocomplete, :inputmode, :list, :form, :tabindex, and ARIA attrs.
  :examples-end)
