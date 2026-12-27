(ns homeostat.jvm-test-runner
  "Runs the engine tests on the JVM: npx shadow-cljs clj-run homeostat.jvm-test-runner/main"
  (:require [clojure.test :as t]
            [homeostat.engine-test]))

(defn main [& _]
  (let [{:keys [fail error]} (t/run-tests 'homeostat.engine-test)]
    (when (pos? (+ fail error))
      (throw (ex-info "Engine tests failed" {:fail fail :error error})))))
