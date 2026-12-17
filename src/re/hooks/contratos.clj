(ns re.hooks.contratos)

;; Convención de argumentos de los hooks (lo que recibe cada uno):
;;   params  - query params (before-load y after-load) o el registro del
;;             formulario a guardar (before-save)
;;   rows    - los registros devueltos por la consulta (after-load)
;;   row     - el registro recién guardado (after-save) o el registro que
;;             existía en la BD antes del borrado (before/after-delete)
;;   id      - el id del registro que se está borrando (before/after-delete)
;;   result  - resultado de la operación en la BD (after-save / after-delete)
;;
;; Ejemplo breve:
;;   (before-save {:nombre "Ana" :password "clave"})
;;     -> el mismo mapa, con :password ya encriptada (o igual si no hay cambios)
;;   (after-load rows params)
;;     -> las filas tal cual
;;   (after-save row result)
;;     -> el retorno se ignora: solo lógica extra (log, avisos, etc.),
;;        no para cambiar el resultado del guardado
;;   (before-delete id row)
;;     -> el retorno se ignora: revisión previa (avisa, chequea permisos);
;;        si necesitas impedir el borrado, lanza una excepción
;;   (after-delete id row result)
;;     -> el retorno se ignora: solo lógica extra (log, avisos, etc.)


;; Enlaces FK detectados en esta tabla (para efectos cruzados, p. ej.
;; actualizar el registro padre al guardar o borrar un hijo):
;;   agente_id -> agentes(id)
;;   cliente_id -> clientes(id)
;;   propiedad_id -> propiedades(id)
;;
;; Para aplicarlos, descomenta y adapta dentro de after-save / before-delete
;; (agrega [re.models.crud :as crud] a los requires):
;;   (crud/Update "<tabla-padre>" {:<campo-padre> <valor>} ["id = ?" (:<columna-fk> row)])

(defn before-save
  "Hook previo al guardado. Comportamiento derivado de las columnas
   de la tabla (llena solo valores vacios, nunca pisa datos del usuario)."
  [params]
  params)

(defn before-load [params]
  params)

(defn after-load [rows params]
  rows)

(defn after-save [row result])

(defn before-delete [id row])

(defn after-delete [id row result])
