(ns re.db.setup-ai
  "Combined one-JVM database setup for an AI-generated project:
   migrate + seed users (equivalent to running `lein migrate` and
   `lein database` in sequence, but with a single JVM startup).
   The seed SQL for generated entities is applied separately via
   sqlite3 so the self-healing retry loop stays cheap."
  (:require
   [re.migrations :as migrations]
   [re.models.cdb :as cdb]))

(defn -main [& _]
  (println "\n--- Ejecutando migraciones ---")
  (migrations/migrate)
  (println "\n--- Creando usuarios ---")
  (cdb/database)
  (println "\n✓ Base de datos configurada."))