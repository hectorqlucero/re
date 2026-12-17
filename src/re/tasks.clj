(ns re.tasks
  "Tareas programadas (batch) del proyecto.

   Una tarea es UN archivo en src/<proyecto>/tasks/<nombre>.clj con una funcion
   de entrada llamada `run` (recibe un vector con los argumentos extra de la
   linea de comandos). Se ejecutan por nombre y estan pensadas para cron/systemd:
   cada corrida es una JVM nueva que hace el trabajo y termina.

     java -jar target/uberjar/<proyecto>.jar --task <nombre>  ; ejecuta una tarea
     java -jar target/uberjar/<proyecto>.jar --task --list    ; lista las tareas
     lein task <nombre>                                       ; en desarrollo

   El codigo de salida es 0 si la tarea corrio y 1 si no existe o lanzo una
   excepcion, para que cron pueda avisar del fallo (asi no falla en silencio).
   Ver docs/24-tutorial-nl-tasks.md."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(def ^:private base
  "Namespace raiz de este despachador, leido al cargar el archivo. El scaffold
   renombra 're' por el nombre del proyecto, asi que aqui queda p.ej.
   'inventario'; las tareas viven en '<base>.tasks.<nombre>'."
  (str *ns*))

(defn- task-dir
  "Directorio (relativo al classpath) donde viven los archivos de tareas.
   `base` ya es el namespace del despachador (p.ej. re.tasks), asi que su
   forma de ruta es directamente el directorio de las tareas."
  []
  (str/replace base "." "/"))

(defn- task-segment
  "Nombre de tarea -> segmento de namespace legal (guiones; acepta guion bajo)."
  [task-name]
  (str/replace (str/trim (str task-name)) "_" "-"))

(defn task-symbol
  "Namespace de una tarea: stock-email -> <base>.stock-email (con base = el
   namespace de este despachador, p.ej. re.tasks)."
  [task-name]
  (symbol (str base "." (task-segment task-name))))

(defn resolve-run
  "La var de `run` de una tarea, o nil si el archivo no existe o no la define."
  [task-name]
  (try
    (requiring-resolve (symbol (str (task-symbol task-name)) "run"))
    (catch Exception _ nil)))

(defn task-names
  "Nombres (ordenados) de las tareas disponibles, leidos del classpath: funciona
   igual con `lein run` (directorio) que dentro del uberjar (entradas de jar)."
  []
  (let [dir (task-dir)
        re (re-pattern (str (java.util.regex.Pattern/quote (str dir "/")) "(.+)\\.clj$"))]
    (if-let [u (io/resource dir)]
      (->> (case (.getProtocol u)
             "file" (map #(str dir "/" (.getName ^java.io.File %))
                         (.listFiles (io/file u)))
             "jar"  (let [jar-file (-> (str u)
                                       (str/replace #"^jar:file:" "")
                                       (str/split #"!") first)]
                      ;; mapv (no map): realiza la entrada DENTRO del with-open;
                      ;; un seq perezoso se leeria con el jar ya cerrado.
                      (with-open [jar (java.util.jar.JarFile. jar-file)]
                        (mapv #(.getName ^java.util.jar.JarEntry %)
                              (enumeration-seq (.entries jar)))))
             [])
           (keep #(second (re-matches re (str %))))
           (map #(str/replace % "_" "-"))
           sort
           vec)
      [])))

(defn- call-run
  "Invoca la funcion `run` de una tarea con los argumentos extra (siempre como
   vector de strings)."
  [run-var params]
  (run-var (vec params)))

(defn run-task!
  "Ejecuta una tarea por nombre. Devuelve 0 si corrio y 1 si no existe o lanzo."
  [task-name params]
  (if-let [run-var (resolve-run task-name)]
    (try
      (call-run run-var params)
      (println (str "  [ok] Tarea '" task-name "' completada."))
      0
      (catch Exception e
        (println (str "  [ERROR] La tarea '" task-name "' fallo: " (.getMessage e)))
        (when-let [c (.getCause e)]
          (println (str "          Causa: " (.getMessage c))))
        1))
    (do
      (println (str "  [ERROR] No existe la tarea '" task-name "'."))
      (let [names (task-names)]
        (println (if (seq names)
                   (str "  Tareas disponibles: " (str/join ", " names))
                   "  Todavia no hay tareas (crea una con re.jar).")))
      1)))

(defn task-cli?
  "True cuando los argumentos piden una tarea (invocacion batch), no el server."
  [args]
  (= "--task" (first args)))

(defn run-cli!
  "Ejecuta una invocacion `--task ...`. Devuelve el codigo de salida."
  [args]
  (let [rest-args (rest args)]
    (if (or (empty? rest-args)
            (= "--list" (first rest-args))
            (= "-l" (first rest-args)))
      (do
        (println "\nTareas disponibles:")
        (let [names (task-names)]
          (if (seq names)
            (doseq [n names] (println (str "  - " n)))
            (println "  (ninguna todavia)")))
        (println "\n  Ejecuta una con:  java -jar <proyecto>.jar --task <nombre>")
        0)
      (let [task-name (first rest-args)
            params (rest rest-args)]
        (println (str "\n=== Tarea: " task-name " ==="))
        (run-task! task-name params)))))

(defn -main
  "Entrada para `lein task <nombre>` y `lein run -m re.tasks ...`."
  [& args]
  (let [args (if (= "--task" (first args)) args (cons "--task" args))
        code (run-cli! args)]
    (shutdown-agents)
    (System/exit code)))
