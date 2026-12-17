(ns re.engine.scaffold-ai
  "Learning hook generation for the entity scaffolder (lein scaffold <t> --ai).

   The scaffolder normally derives hooks from column-name heuristics (password
   hashing, slug/token filling). This namespace adds an opt-in AI layer with a
   closed learning loop:

   - RETRIEVAL  prior hook sources the user confirmed are stored in
               resources/examples/handlers/scaffold/<table>.clj (the same
               convention re-ai's RAG index already ingests) and reused as
               few-shot examples for the current table.
   - GENERATE   a local Ollama server (JDK 11+'s java.net.http - no new deps)
               proposes the six hook fns, including cross-table side effects
               (e.g. updating a parent counter when a detail row is saved or
               deleted) scoped to the table's FK graph.
   - VERIFY     the proposal must parse, define the six hooks with the exact
               engine arities, and compile on the project classpath. Anything
               else is rejected and the caller falls back to the heuristic stub.
   - LEARN      every confirmed-and-applied hook is saved back into the example
               store and every AI run is recorded in learning/scaffold-outcomes.jsonl
               so 'smarter each time' is measurable (lein scaffold --stats).

   Everything is best-effort: a failing or absent Ollama never blocks or
   corrupts scaffolding. No new dependencies are added."
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io PushbackReader StringReader]
           [java.net URI]
           [java.net.http HttpClient HttpRequest HttpRequest$BodyPublishers
            HttpResponse HttpResponse$BodyHandlers]
           [java.time Duration]))

(def default-model
  "Ollama model used when none is given (matches the re-ai tool default)."
  "qwen2.5-coder:7b")

(def ^:private ollama-chat-url "http://localhost:11434/api/chat")

(def ^:dynamic *ollama-opts*
  "Connection defaults for the local Ollama server. Short connect timeout so a
   cold server degrades fast; generous request timeout for slow completions."
  {:url ollama-chat-url
   :connect-timeout-ms 2000
   :timeout-ms 120000})

(def ^:dynamic *ollama-model* default-model)

;; ---------------------------------------------------------------------------
;; Ollama transport (java.net.http, JDK 11+)
;; ---------------------------------------------------------------------------

(defn chat-ollama
  "POST chat messages to a local Ollama /api/chat endpoint. Returns the
   assistant text or nil on any failure (never throws)."
  [messages & [opts]]
  (let [{:keys [url connect-timeout-ms timeout-ms model]}
        (merge *ollama-opts* {:model default-model} opts)]
    (try
      (let [client (-> (HttpClient/newBuilder)
                       (.connectTimeout (Duration/ofMillis (long connect-timeout-ms)))
                       (.build))
            body (json/generate-string
                  {:model model
                   :messages messages
                   :stream false
                   :options {:temperature 0.1 :num_predict 6000}})
            request (-> (HttpRequest/newBuilder (URI/create (str url)))
                        (.timeout (Duration/ofMillis (long timeout-ms)))
                        (.header "Content-Type" "application/json")
                        (.POST (HttpRequest$BodyPublishers/ofString body))
                        (.build))
            response (.send client request (HttpResponse$BodyHandlers/ofString))]
        (when (= 200 (.statusCode response))
          (some-> (json/parse-string (.body response) true)
                  (get-in [:message :content]))))
      (catch Exception e
        (println (str "  [AI] No se pudo conectar con Ollama en " url
                      " (" model "): " (.getMessage e)))
        nil))))

(def ^:dynamic *chat*
  "Injected chat function: (fn [messages] -> assistant text or nil). Rebound in
   tests; defaults to a real local Ollama call."
  (fn [messages]
    (chat-ollama messages (merge *ollama-opts* {:model *ollama-model*}))))

;; ---------------------------------------------------------------------------
;; Prompt construction
;; ---------------------------------------------------------------------------

(defn schema-description
  "LLM-readable schema summary for one table: columns with types and the FK
   graph (used both for prompting and for the deterministic FK guidance)."
  [table-name columns fks]
  (str "TABLA (tabla principal): " (name table-name) "\n"
       "COLUMNAS (columna: tipo):\n"
       (str/join "\n"
                 (map (fn [c]
                        (format "  %s : %s" (:column_name c) (or (:type_name c) "?")))
                      columns))
       "\nRELACIONES FK (columna -> tabla_padre(columna_padre)):\n"
       (if (seq fks)
         (str/join "\n"
                   (map (fn [{:keys [column references-table references-column]}]
                          (format "  %s -> %s(%s)"
                                  (name column) (name references-table)
                                  (name references-column)))
                        fks))
         "  (ninguna)")))

(def ^:private system-prompt
  (str "Eres un disenador senior de hooks del framework CGEN. Generas hooks de Clojure defensivos para entidades.\n"
       "REGLAS OBLIGATORIAS:\n"
       "- Escribe SOLO codigo Clojure con las seis funciones de hook. Sin explicaciones, sin markdown.\n"
       "- Firmas exactas:\n"
       "    (defn before-save [params])\n"
       "    (defn before-load [params])\n"
       "    (defn after-load [rows params])\n"
       "    (defn after-save [row result])\n"
       "    (defn before-delete [id row])\n"
       "    (defn after-delete [id row result])\n"
       "- params es el mapa del registro a guardar; rows son las filas consultadas; row es el registro\n"
       "  recien guardado (after-save) o el que existia antes del borrado (before/after-delete);\n"
       "  id es el id del registro que se borra; result es el resultado de la operacion en la BD.\n"
       "- Nunca pises valores del usuario: llena solo campos vacios.\n"
       "- Referencia SOLO columnas listadas en COLUMNAS y RELACIONES FK. Nunca inventes tablas ni columnas.\n"
       "- Para efectos en otra tabla usa (crud/Update \"tabla\" {columna valor} [\"id = ?\" id]) o\n"
       "  (crud/Query! \"sql\" [param1 param2]). \"id\" en el where es el id del registro relacionado.\n"
       "- Comentarios y mensajes en espanol.\n"
       "- El retorno de after-save, before-delete y after-delete se IGNORA: usa after-save para efectos\n"
       "  posteriores al guardado y before-delete para impedir el borrado lanzando una excepcion, o para\n"
       "  efectos que deben ocurrir antes del borrado.\n"
       "- Ante la duda deja codigo comentado en lugar de implementarlo.\n"))

(defn- examples-section
  "Few-shot block: previously confirmed hooks in this project, as style guides."
  [selected]
  (if (seq selected)
    (str "\nEJEMPLOS APRENDIDOS EN ESTE PROYECTO (patrones que el usuario ya confirmo en corridas\n"
         "anteriores; usalos como guia de estilo, no los copies textualmente):\n"
         (str/join "\n"
                   (map (fn [[tbl src]]
                          (str "--- ejemplo aprendido: " tbl " ---\n" src "\n--- fin ejemplo ---"))
                        selected))
         "\n")
    ""))

(defn build-messages
  "Chat messages (system + user) for an AI hook proposal."
  [table-name columns fks selected-examples]
  [{:role "system" :content system-prompt}
   {:role "user"
    :content (str "Genera el hook para la tabla '" (name table-name) "'.\n\n"
                  (schema-description table-name columns fks)
                  "\n"
                  (examples-section selected-examples)
                  "\nINSTRUCCIONES:\n"
                  "- Escribe las seis funciones completas para '" (name table-name) "'.\n"
                  "- Si hay una relacion FK donde tenga sentido propagar cambios al padre (p. ej. un contador\n"
                  "  como stock, saldo o total que el padre mantiene, o un estado que debe reflejarse en el\n"
                  "  padre), implementalo de forma defensiva en after-save y before-delete con crud/Update.\n"
                  "- Si no hay nada que propagar, deja after-save y before-delete como no-ops y agrega solo\n"
                  "  un comentario senalando el vinculo FK detectado.\n")}])

;; ---------------------------------------------------------------------------
;; Verification (never write unverified code)
;; ---------------------------------------------------------------------------

(defn extract-clojure
  "Pull Clojure source out of an LLM response: prefers a fenced block; otherwise,
   when the text has a prose preamble, cuts before the first (ns / (defn line.
   Source that already starts with code is returned unchanged."
  [text]
  (let [t (or text "")
        fenced (re-find #"(?s)```(?:clojure)?\s*\n?(.*?)```" t)
        base (str/trim (or (second fenced) t))
        starts-code? (or (str/starts-with? base "(ns ")
                         (str/starts-with? base "(defn "))
        cut-at-marker (fn [m]
                        (when-let [i (str/index-of base (str "\n" m))]
                          (inc i)))]
    (str/trim
     (if starts-code?
       base
       (if-let [i (or (cut-at-marker "(ns ") (cut-at-marker "(defn "))]
         (subs base i)
         base)))))

(defn- read-all-forms
  "All top-level forms from a string, no evaluation. Nil when unparseable."
  [s]
  (try
    (with-open [r (PushbackReader. (StringReader. s))]
      (binding [*read-eval* false]
        (loop [acc []]
          (let [form (read {:eof ::eof :read-cond :allow} r)]
            (if (= ::eof form) acc (recur (conj acc form)))))))
    (catch Exception _ nil)))

(defn top-level-forms
  "Parse s into top-level forms. When trailing prose breaks the parse, retries
   by trimming trailing lines (up to 16) so the code prefix is still parsed.
   Nil when nothing parses."
  [s]
  (or (read-all-forms s)
      (let [lines (str/split-lines s)]
        (loop [drop-n 1]
          (let [kept (take (- (count lines) drop-n) lines)]
            (cond
              (empty? kept) nil
              (> drop-n 16) nil
              :else (or (read-all-forms (str/join "\n" kept))
                        (recur (inc drop-n)))))))))

(def ^:private hook-arities
  "Hook fn name -> engine-required argument count."
  {"before-save" 1
   "before-load" 1
   "after-load" 2
   "after-save" 2
   "before-delete" 2
   "after-delete" 3})

(defn- analyzed-hooks
  "Split parsed forms into the recognized hook defns plus any stray forms."
  [forms]
  (let [defns (filter (fn [f] (and (seq? f) (= 'defn (first f)) (symbol? (second f))
                                   (vector? (nth f 2 nil))))
                      forms)
        by-name (into {} (map (fn [f] [(str (second f)) f]) defns))]
    {:defns defns :by-name by-name}))

(defn validate-hook-src
  "Verify an LLM hook candidate: parseable, defines the six hooks with the exact
   arities. Returns {:ok? bool :reason kw :src str :defns [...] :arities {}}. The
   :src is the cleaned source to wrap; it is nil when unparseable."
  [raw]
  (let [src (extract-clojure raw)
        forms (top-level-forms src)]
    (cond
      (nil? forms) {:ok? false :reason :unparseable :src nil}
      :else
      (let [{:keys [by-name]} (analyzed-hooks forms)
            names (set (keys by-name))
            missing (vec (remove names (keys hook-arities)))
            bad-arity (vec (for [[name arity] hook-arities
                                 :when (and (contains? names name)
                                            (not= arity (count (nth (by-name name) 2))))]
                             name))]
        (cond
          (seq missing)
          {:ok? false :reason :missing-hooks :missing missing :src src}

          (seq bad-arity)
          {:ok? false :reason :bad-arity :fns bad-arity :src src}

          :else
          {:ok? true :reason nil :src src :defns (keys by-name)
           :arities (into {} (map (fn [[k v]] [k (count (nth v 2))]) by-name))})))))

(defn cross-table?
  "True when the proposed hook source mutates another table (the risky case that
   always warrants explicit confirmation)."
  [src]
  (boolean (re-find #"(?i)\bcrud/(?:Update|Insert|Delete|Query!)\b" (or src ""))))

;; ---------------------------------------------------------------------------
;; Namespace wrapping
;; ---------------------------------------------------------------------------

(def ^:private require-map
  "Usage marker -> [namespace alias], detected by scanning the hook source.
   Sorted so generated :require forms are deterministic."
  (into (sorted-map)
        {"str/"  ["clojure.string" "str"]
         "util/" ["re.models.util" "util"]
         "crud/" ["re.models.crud" "crud"]
         "jdbc/" ["clojure.java.jdbc" "jdbc"]}))

(defn detect-requires
  "Which framework/stdlib namespaces the hook source actually uses (vector of
   [namespace alias] pairs, in require-map order)."
  [src]
  (vec (for [[marker [ns alias]] require-map
             :when (str/includes? (or src "") marker)]
         [ns alias])))

(defn ns-segment
  "Table name -> Clojure namespace segment (underscores become dashes).
   Mirrors re.engine.scaffold/hook-namespace-segment; kept local to avoid a
   circular require."
  [table-name]
  (str/replace (name table-name) #"_" "-"))

(def hook-doc-header
  "Argument-convention header embedded in AI-generated hook namespaces. Mirrors
   the heuristic stub header so both kinds of hooks document the same contract."
  (str ";; Convencion de argumentos de los hooks (lo que recibe cada uno):\n"
       ";;   params  - query params (before-load y after-load) o el registro del\n"
       ";;             formulario a guardar (before-save)\n"
       ";;   rows    - los registros devueltos por la consulta (after-load)\n"
       ";;   row     - el registro recien guardado (after-save) o el registro que\n"
       ";;             existia en la BD antes del borrado (before/after-delete)\n"
       ";;   id      - el id del registro que se esta borrando (before/after-delete)\n"
       ";;   result  - resultado de la operacion en la BD (after-save / after-delete)\n"
       ";;\n"
       ";; Hook generado con asistencia de IA y confirmado por el usuario.\n"
       ";; Revisa la logica antes de usarla en produccion.\n"))

(defn wrapped-hook-ns
  "Wrap the LLM's six hook fns in a full namespace: requires detected from
   usage, the standard argument-convention header, and the fns themselves."
  [base-ns table-name src]
  (str "(ns " base-ns ".hooks." (ns-segment table-name)
       (let [reqs (detect-requires src)]
         (when (seq reqs)
           (str "\n  (:require\n   "
                (str/join "\n   " (map (fn [[ns alias]]
                                         (str "[" ns " :as " alias "]"))
                                       reqs))
                ")")))
       ")\n\n"
       hook-doc-header
       "\n" src "\n"))

(defn compile-check
  "True when src loads without error on the project classpath (loads requires
   normally; used only for LLM output that already passed structural checks)."
  [src]
  (try (load-string src) true (catch Exception _ false)))

;; ---------------------------------------------------------------------------
;; Learning store (resources/examples/handlers/scaffold/) and outcomes
;; ---------------------------------------------------------------------------

(def ^:dynamic *examples-root*
  "Project root the example store lives under. Rebound in tests."
  (io/file "resources"))

(defn examples-dir
  "Directory holding confirmed hook examples, one file per table."
  []
  (io/file *examples-root* "examples" "handlers" "scaffold"))

(defn list-learned
  "Map table-name -> confirmed hook source currently in the example store."
  []
  (let [^java.io.File dir (examples-dir)]
    (if (.isDirectory dir)
      (into {}
            (for [^java.io.File f (.listFiles dir)
                  :when (.endsWith (.getName f) ".clj")]
              [(-> f .getName (str/replace #"\.clj$" "")) (slurp f)]))
      {})))

(defn save-learned-example!
  "Store a confirmed hook source as a learned example for future scaffolds.
   Returns the file (never throws)."
  [table-name src]
  (try
    (let [^java.io.File f (io/file (examples-dir) (str (name table-name) ".clj"))]
      (io/make-parents f)
      (spit f src)
      f)
    (catch Exception _ nil)))

(defn- score-example
  "Relevance of one learned example to the table being scaffolded: exact table
   name dominates; shared FK parents and column mentions raise the score."
  [table-name column-names fk-parents [ex-table src]]
  (let [col-mentions (count (filter #(str/includes? (or src "") (str ":" %))
                                    column-names))
        fk-mentions  (count (filter #(str/includes? (or src "") (name %))
                                    fk-parents))]
    (+ (if (= table-name ex-table) 100 0)
       (min 6 col-mentions)
       (min 6 fk-mentions))))

(defn select-examples
  "Top (<= 2) learned examples for a table, most relevant first."
  [table-name column-names fks learned]
  (let [fk-parents (map (comp keyword :references-table) fks)
        scored (map (fn [[t src]]
                      [t src (score-example table-name column-names fk-parents
                                            [t src])])
                    learned)]
    (->> scored
         (sort-by (fn [[_ _ s]] (- s)))
         (map (fn [[t src _]] [t src]))
         (take 2)
         vec)))

(def ^:dynamic *outcomes-file*
  "JSONL file recording every AI scaffold run (best-effort)."
  (io/file "learning" "scaffold-outcomes.jsonl"))

(defn record-outcome!
  "Append one scaffold run outcome. Never throws."
  [m]
  (try
    (let [^java.io.File f *outcomes-file*]
      (io/make-parents f)
      (spit f
            (str (json/generate-string (assoc m :ts (str (java.time.Instant/now)))) "\n")
            :append true))
    m
    (catch Exception _ m)))

(defn load-scaffold-outcomes
  "All recorded scaffold outcomes."
  []
  (let [^java.io.File f *outcomes-file*]
    (if (.exists f)
      (try
        (->> (str/split-lines (slurp f))
             (keep (fn [line]
                     (let [s (str/trim line)]
                       (when (seq s)
                         (try (json/parse-string s true) (catch Exception _ nil))))))
             vec)
        (catch Exception _ []))
      [])))

(defn scaffold-metrics
  "Roll-up of recorded scaffold runs, useful for the --stats flag."
  []
  (let [os (load-scaffold-outcomes)]
    {:total (count os)
     :by-mode (frequencies (keep :mode os))
     :ok (count (filter :ok os))
     :applied (count (filter :applied os))
     :by-table (frequencies (keep :table os))}))

;; ---------------------------------------------------------------------------
;; Orchestration
;; ---------------------------------------------------------------------------

(defn propose-hook
  "Full AI hook proposal for a table: retrieve learned examples -> build prompt
   -> chat -> extract -> verify -> wrap. Returns
   {:ok? bool :reason kw :source str (wrapped ns when ok)
    :retrieved int :cross-table? bool :elapsed-ms int}. Never throws."
  [table-name columns fks base-ns]
  (let [start (System/nanoTime)
        learned (list-learned)
        column-names (mapv :column_name columns)
        selected (select-examples (name table-name) column-names fks learned)
        messages (build-messages table-name columns fks selected)
        finish (fn [m] (assoc m :retrieved (count selected)
                              :elapsed-ms (long (/ (- (System/nanoTime) start) 1e6))))]
    (try
      (let [text (try (*chat* messages) (catch Exception _ nil))]
        (if (str/blank? text)
          (finish {:ok? false :reason :no-llm})
          (let [v (validate-hook-src text)]
            (if (:ok? v)
              (finish {:ok? true :reason nil
                       :source (wrapped-hook-ns base-ns table-name (:src v))
                       :cross-table? (cross-table? (:src v))})
              (finish (select-keys v [:ok? :reason :missing :fns]))))))
      (catch Exception e
        (finish {:ok? false :reason :error
                 :error (str (.getMessage e))})))))

(defn confirm!
  "Ask y/N on stdin. Returns true only on an explicit yes. nil/EOF (e.g. piped
   stdin in CI) is a decline. :force? skips the prompt and returns true."
  [prompt & {:keys [force?] :or {force? false}}]
  (if force?
    true
    (try
      (print prompt)
      (flush)
      (let [line (read-line)]
        (boolean (and line (re-find #"(?i)^\s*y(?:es)?\b" line))))
      (catch Exception _ false))))

(defn print-scaffold-metrics
  "Console summary of recorded scaffold runs (Spanish, for --stats)."
  []
  (let [m (scaffold-metrics)
        fmt (fn [[k v]] (str "  " (name k) ": " v))]
    (println "Estadisticas de aprendizaje del scaffold (learning/scaffold-outcomes.jsonl):")
    (println (str "  Total de corridas con IA:  " (:total m)))
    (println (str "  Hook aplicado:             " (:applied m)))
    (println (str "  Corridas exitosas:         " (:ok m)))
    (println "  Por modo:")
    (doseq [line (map fmt (:by-mode m))] (println line))
    (println "  Por tabla:")
    (doseq [line (map fmt (:by-table m))] (println line))
    m))