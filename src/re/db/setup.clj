(ns re.db.setup
  "Combined one-JVM database setup for a demo/framework project:
   migrate + seed users + seed demo data (equivalent to running
   `lein migrate`, `lein database` and `lein seed-non-users localdb`
   in sequence, but with a single JVM startup)."
  (:require
   [re.migrations :as migrations]
   [re.models.cdb :as cdb]))

(defn -main [& _]
  (println "\n--- Ejecutando migraciones ---")
  (migrations/migrate)
  (println "\n--- Creando usuarios ---")
  (cdb/database)
  (println "\n--- Sembrando datos de ejemplo (non-users) ---")
  (cdb/seed-non-users "localdb")
  (println "\n✓ Base de datos demo configurada."))