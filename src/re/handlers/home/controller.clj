(ns re.handlers.home.controller
  (:require
   [buddy.hashers :as hashers]
   [clojure.string :as st]
   [re.config.loader :as cfg]
   [re.i18n.core :as i18n]
   [re.handlers.home.model :refer [get-user get-users update-password]]
   [re.handlers.home.view :refer [change-password-view forgot-password-view home-view main-view
                                    temp-password-view]]
   [re.layout :refer [application]]
   [re.models.email :as email]
   [re.models.util :refer [get-session-id user-auth]]
   [ring.util.response :refer [redirect]]))

(defn- generate-temp-password []
  (let [chars "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%^&*()-_=+"
        rnd (java.security.SecureRandom.)]
    (apply str (repeatedly 12 #(nth chars (.nextInt rnd (count chars)))))))

(defn- valid-email-config? []
  (let [cfg-map (cfg/get-app-config)
        host (:email-host cfg-map)
        user (:email-user cfg-map)
        passwd (:email-passwd cfg-map)]
    (and (not (st/blank? host)) (not= host "change_me")
         (not (st/blank? user)) (not= user "change_me")
         (not (st/blank? passwd)) (not= passwd "change_me"))))

(defn- temp-password-email-body [to temp-pass]
  {:from (or (:email-user (cfg/get-app-config)) "no-reply@example.com")
   :to to
   :subject (i18n/tr :temp-password/created)
   :body [{:type "text/plain"
           :content (str (i18n/tr :success/temp-password) "\n\n"
                         (i18n/tr :temp-password/title) ": " temp-pass "\n\n"
                         (i18n/tr :temp-password/copy-warning))}]})

(defn- send-temp-password-email [email-address temp-pass]
  (try
    (let [body (temp-password-email-body email-address temp-pass)
          result (email/send-email body)]
      (if (= 0 (:code result))
        {:ok true}
        {:ok false :error (str "SMTP send failed: " (pr-str result))}))
    (catch Exception e
      {:ok false :error (.getMessage e)})))

(defn main
  [request]
  (let [title (i18n/tr :layout/home)
        ok (get-session-id request)
        js nil
        content (if (> ok 0)
                  (home-view)
                  [:h2.text-info.text-center (i18n/tr :auth/welcome)])]
    (application request title ok js content)))

(defn login
  [request]
  (let [title (i18n/tr :auth/login)
        ok (get-session-id request)
        js nil
        content (main-view title)]
    (application request title ok js content)))

;; ---------------------------------------------------------------------------
;; Login attempt limiting (P0 security)
;; In-memory store keyed by [username client-ip]. The framework is a
;; single-process runtime by design, so an atom is adequate; a shared/DB store
;; would be the later multi-instance step. Config: :security
;; {:max-login-attempts n :lockout-duration seconds}.
;; ---------------------------------------------------------------------------

(def ^:private login-failures (atom {}))

(defn- login-limit-config
  "Read :security/:max-login-attempts and :lockout-duration from app-config."
  []
  (let [sec (or (:security (cfg/get-app-config)) {})]
    {:max-attempts (long (or (:max-login-attempts sec) 5))
     :lockout-secs (long (or (:lockout-duration sec) 900))}))

(defn login-attempt-state
  "Pure. Given the current failure `entry` (nil or {:count n :locked-until ms})
   and the current time, decide whether a new attempt is allowed.
   Returns {:allowed? bool :retry-after-secs long}."
  [entry now-ms max-attempts lockout-secs]
  (let [locked-until (long (or (:locked-until entry) 0))]
    (if (> locked-until now-ms)
      {:allowed? false
       :retry-after-secs (long (Math/ceil (/ (- locked-until now-ms) 1000.0)))}
      {:allowed? true :retry-after-secs 0})))

(defn login-failure-next
  "Pure. The next failure entry after one more failed attempt. While already
   locked the lockout end is preserved (no extension on repeat attempts)."
  [entry now-ms max-attempts lockout-secs]
  (let [n (inc (long (or (:count entry) 0)))
        already-locked? (> (long (or (:locked-until entry) 0)) now-ms)
        locked-until (cond
                       already-locked? (:locked-until entry)
                       (>= n (long max-attempts))
                       (+ now-ms (* (long lockout-secs) 1000))
                       :else 0)]
    {:count n :locked-until locked-until}))

(defn login-attempt-allowed?
  "Is a new login attempt for `key` allowed right now?"
  [key now-ms]
  (let [{:keys [max-attempts lockout-secs]} (login-limit-config)]
    (:allowed? (login-attempt-state (get @login-failures key)
                                    now-ms max-attempts lockout-secs))))

(defn register-login-failure!
  "Record one failed attempt for `key`; returns the new entry.
   Repeated failures while locked do not extend the lockout."
  [key now-ms]
  (let [{:keys [max-attempts lockout-secs]} (login-limit-config)
        current (get @login-failures key)
        state (login-attempt-state current now-ms max-attempts lockout-secs)]
    (if (:allowed? state)
      (let [next (login-failure-next current now-ms max-attempts lockout-secs)]
        (swap! login-failures assoc key next)
        next)
      (or current {:count 0 :locked-until 0}))))

(defn clear-login-failures!
  "Reset failure tracking (after a successful login)."
  [key]
  (swap! login-failures dissoc key)
  nil)

(defn login-user
  [{:keys [params session remote-addr headers]}]
  (let [title (i18n/tr :auth/login)
        username (:username params)
        password (:password params)
        client-ip (or (some-> (get headers "x-forwarded-for")
                              (st/split #",")
                              first
                              st/trim
                              not-empty)
                      (str remote-addr))
        key [username client-ip]
        now-ms (System/currentTimeMillis)
        row (first (get-user username))
        active (:active row)
        return-path "/"
        back-msg (i18n/tr :common/back)
        error-general (i18n/tr :error/general)
        content-error-general [:p error-general [:a {:href return-path} back-msg]]
        error-forbidden (i18n/tr :auth/invalid-credentials)
        content-error-forbidden [:p error-forbidden [:a {:href return-path} back-msg]]
        error-locked (i18n/tr :auth/too-many-attempts)
        content-error-locked [:p error-locked [:a {:href return-path} back-msg]]]
    (if (login-attempt-allowed? key now-ms)
      (cond
        (not= active "T")
        (do (register-login-failure! key now-ms)
            (application params title 0 nil content-error-forbidden))

        (hashers/check password (:password row))
        (do (clear-login-failures! key)
            (-> (redirect "/")
                (assoc :session (assoc session :user_id (:id row)))))

        :else
        (do (register-login-failure! key now-ms)
            (application params title 0 nil content-error-general)))
      (application params title 0 nil content-error-locked))))

(defn forgot-password
  [request]
  (let [title (i18n/tr :auth/reset-password)
        ok (get-session-id request)
        js nil
        content (forgot-password-view nil nil)]
    (application request title ok js content)))

(defn process-forgot-password
  [{:keys [params] :as request}]
  (let [title (i18n/tr :auth/reset-password)
        ok (get-session-id request)
        email (:email params)
        row (when (not (st/blank? email)) (first (get-user email)))]
    (if row
      (let [temp-pass (generate-temp-password)
            result (update-password (:username row) (hashers/derive temp-pass))]
        (if (> result 0)
          (let [email-address (:email row)
                email-message (cond
                                (not (valid-email-config?))
                                (i18n/tr :auth/reset-password-contact-admin)

                                (st/blank? email-address)
                                (i18n/tr :auth/reset-password-contact-admin)

                                :else
                                (let [send-result (send-temp-password-email email-address temp-pass)]
                                  (if (:ok send-result)
                                    (i18n/tr :auth/reset-password-sent)
                                    (i18n/tr :auth/reset-password-contact-admin))))]
            (application request title ok nil
                         (forgot-password-view email email-message)))
          (application request title ok nil
                       (forgot-password-view email (i18n/tr :auth/reset-password-contact-admin)))))
      (application request title ok nil
                   (forgot-password-view email (i18n/tr :auth/email-not-found))))))

(defn change-password
  [request]
  (let [title (i18n/tr :auth/change-password)
        ok (get-session-id request)
        js nil
        content (change-password-view request title)]
    (application request title ok js content)))

(defn temp-password
  [request]
  (if (user-auth request ["A" "S"])
    (let [title (i18n/tr :temp-password/title)
          ok (get-session-id request)
          users (get-users)
          content (temp-password-view users nil nil nil)]
      (application request title ok nil content))
    (redirect "/")))

(defn process-temp-password
  [{:keys [params] :as request}]
  (if (user-auth request ["A" "S"])
    (let [title (i18n/tr :temp-password/title)
          ok (get-session-id request)
          username (:username params)
          users (get-users)
          row (when username (first (get-user username)))]
      (if (and row (= (:active row) "T"))
        (let [temp-pass (generate-temp-password)
              result (update-password username (hashers/derive temp-pass))]
          (if (> result 0)
            (let [email-address (:email row)
                  email-message (cond
                                  (not (valid-email-config?))
                                  (i18n/tr :error/email-not-configured)

                                  (st/blank? email-address)
                                  (i18n/tr :error/no-email-address)

                                  :else
                                  (let [send-result (send-temp-password-email email-address temp-pass)]
                                    (if (:ok send-result)
                                      (i18n/tr :temp-password/email-sent {:email email-address})
                                      (i18n/tr :temp-password/email-failed {:error (:error send-result)}))))]
              (application request title ok nil
                           (temp-password-view users username
                                               (str (i18n/tr :success/temp-password) ". " email-message)
                                               temp-pass)))
            (application request title ok nil
                         (temp-password-view users username (i18n/tr :error/password-update) nil))))
        (application request title ok nil
                     (temp-password-view users username (i18n/tr :error/user-not-found) nil))))
    (redirect "/")))

(defn process-password
  [{:keys [params session] :as request}]
  (let [title (i18n/tr :auth/login)
        user-id (:user_id session)
        username (:email params)
        password (:password params)
        row (first (get-user username))
        return-path "/home/login"
        back-msg (i18n/tr :common/back)
        error-general (i18n/tr :error/general)
        content-error-general [:p error-general [:a {:href return-path} back-msg]]]
    (if (nil? user-id)
      (redirect "/home/login")
      (if (and row (= (:active row) "T") (= (:id row) user-id))
        (let [confirm-password (:confirm-password params)]
          (cond
            (or (st/blank? password) (st/blank? confirm-password))
            (application request title (get-session-id request) nil
                         [:p (i18n/tr :validation/password-required)])

            (not= password confirm-password)
            (application request title (get-session-id request) nil
                         [:p (i18n/tr :validation/password-confirmation)])

            :else
            (let [result (or (update-password username (hashers/derive password)) 0)]
              (if (> result 0)
                (-> (redirect "/home/login")
                    (assoc :session {}))
                (application request title (get-session-id request) nil content-error-general)))))
        (application request title (get-session-id request) nil content-error-general)))))

(defn logoff-user
  [_]
  (-> (redirect "/")
      (assoc :session {})))

(comment
  (:username (first (get-users))))
