(ns homeostat.engine-test
  (:require [clojure.test :refer [deftest is testing]]
            [homeostat.engine :as e]))

(defn- run-for
  "Steps state at 60 frames a second for secs seconds."
  [state secs]
  (reduce (fn [s _] (e/step s (/ 1.0 60))) state (range (long (* secs 60)))))

(defn- run-until-stable
  [state max-secs]
  (loop [s state]
    (if (or (:stable? s) (> (:t s) max-secs)) s (recur (e/step s (/ 1.0 60))))))

(deftest create-is-repeatable
  (is (= (e/create 42) (e/create 42)))
  (is (not= (:w (e/create 1)) (:w (e/create 2)))))

(deftest random-numbers-match-mulberry32
  ;; Fixed values, so the JVM and JavaScript builds are checked against the
  ;; same numbers.
  (let [s (e/create 7)]
    (is (= 4 (count (:w s))))
    (is (every? #(= 4 (count %)) (:w s)))
    (is (every? #(and (>= % -1.0) (< % 1.0)) (flatten (:w s))))
    (is (= [-1.0 -1.0 -1.0 -1.0] (mapv #(get-in s [:w % %]) (range 4))))
    ;; Golden values, worked out on the JVM. The same test in JavaScript
    ;; checks that both platforms make the same random numbers.
    (is (= 391695981 (:rng s)))
    (is (= -0.43958240654319525 (get-in s [:w 0 1])))
    (is (= -0.8733996128663422 (get-in s [:x 0])))
    (is (= 13 (:clicks (run-for s 10))))))

(deftest same-seed-same-run
  (is (= (run-for (e/create 9) 10) (run-for (e/create 9) 10))))

(deftest needles-stay-on-the-dial
  (let [end (get-in e/default-params [:end])]
    (doseq [seed (range 10)]
      (let [s (run-for (-> (e/create seed) (e/kick 0 50.0) (e/kick 2 -50.0)) 5)]
        (is (every? #(<= (- end) % end) (:x s)))))))

(deftest a-lone-unit-settles
  ;; One unit with only its own fixed weight is a damped spring.
  (let [s (run-for (e/create 3 {:units 1}) 20)]
    (is (< (abs (first (:x s))) 1e-3))
    (is (:stable? s))
    (is (zero? (:clicks s)))))

(deftest kick-adds-velocity
  (let [s (e/create 5)]
    (is (= (+ (get-in s [:v 2]) 2.5) (get-in (e/kick s 2 2.5) [:v 2])))))

(deftest a-unit-held-out-clicks-after-the-dwell
  (let [s0    (-> (e/create 11 {:units 1 :damping 0.0 :self-weight 0.0})
                  (assoc :x [1.4] :v [0.0]))
        dwell (get-in s0 [:params :dwell])
        early (run-for s0 (* 0.5 dwell))
        late  (run-for s0 (+ dwell 0.05))]
    (is (zero? (:clicks early)))
    (is (= 1 (:clicks late)))
    (is (some? (get-in late [:clicked-at 0])))
    (is (e/flashing? late 0))))

(deftest rewiring-keeps-the-self-weight
  (let [s (run-until-stable (e/create 21) 120)]
    (is (pos? (:clicks s)) "seed 21 needs to hunt for this test to mean much")
    (is (= [-1.0 -1.0 -1.0 -1.0] (mapv #(get-in s [:w % %]) (range 4))))))

(deftest ultrastability
  (testing "every seed finds a stable wiring within two minutes"
    (doseq [seed (range 25)]
      (let [s (run-until-stable (e/create seed) 120)]
        (is (:stable? s) (str "seed " seed " did not settle"))
        (is (every? #(e/in-zone? s %) (range 4)))))))

(deftest hunt-clicks-start-over-after-calm
  (let [s (run-until-stable (e/create 21) 120)
        n (:hunt-clicks s)]
    (is (= n (:clicks s)))
    (is (:settled? s))
    ;; Pin needle 0 past the limit: the next click starts a new hunt.
    (let [pinned (loop [s (assoc s :x (assoc (:x s) 0 1.5)), k 0]
                   (if (or (> (:clicks s) n) (> k 600))
                     s
                     (recur (-> s (assoc-in [:x 0] 1.5) (e/step (/ 1.0 60))) (inc k))))]
      (is (= (inc n) (:clicks pinned)))
      (is (= 1 (:hunt-clicks pinned))))))

(deftest reset-keeps-params
  (let [s (e/create 1 {:damping 2.0})]
    (is (= 2.0 (get-in (e/reset s 2) [:params :damping])))
    (is (= (e/create 2 {:damping 2.0}) (e/reset s 2)))))

(deftest big-frame-gaps-are-capped
  (let [s (e/step (e/create 4) 10.0)]
    (is (< (:t s) 0.2))))

(deftest level-means-no-push
  (is (= [0.0 0.0 0.0 0.0] (e/tilt-disturbance e/default-params 0.0 0.0))))

(deftest tilt-pushes-by-row
  (let [gain (:tilt-gain e/default-params)]
    (testing "left-right tilt pushes every needle the same way"
      (is (= (vec (repeat 4 (* gain 0.5))) (e/tilt-disturbance e/default-params 0.5 0.0))))
    (testing "forward-back tilt pushes the two rows opposite ways"
      (is (= [(* gain 0.5) (* gain 0.5) (* gain -0.5) (* gain -0.5)]
             (e/tilt-disturbance e/default-params 0.0 0.5))))))

(deftest a-steady-push-offsets-a-lone-unit
  ;; A lone unit settles where its spring balances the push: x = d / gain.
  (let [s0 (e/create 3 {:units 1})
        {:keys [gain]} (:params s0)
        s  (reduce (fn [s _] (e/step s (/ 1.0 60) [3.0])) s0 (range (* 20 60)))]
    (is (< (abs (- (first (:x s)) (/ 3.0 gain))) 1e-3))))

(deftest shake-kicks-every-needle
  (let [s0   (e/create 8)
        s    (e/shake s0)
        kick (get-in s0 [:params :shake-kick])]
    (is (every? #(== kick (abs %)) (map - (:v s) (:v s0))))
    (is (not= (:rng s0) (:rng s)) "shake draws from the generator")
    (is (= s (e/shake s0)) "and is repeatable")
    (is (every? #(== (* 2 kick) (abs %)) (map - (:v (e/shake s0 2.0)) (:v s0))))))

(deftest adapts-to-a-steady-tilt
  ;; Ultrastability: under a steady tilt, the units keep rewiring until they
  ;; find a wiring that holds every needle in its zone despite the push.
  (let [d (e/tilt-disturbance e/default-params 0.4 0.0)]
    (doseq [seed (range 10)]
      (let [s (loop [s (e/create seed)]
                (if (or (:stable? s) (> (:t s) 200)) s (recur (e/step s (/ 1.0 60) d))))]
        (is (:stable? s) (str "seed " seed " did not adapt to the tilt"))))))

(deftest a-locked-unit-never-clicks
  (let [s0 (-> (e/create 11 {:units 2 :damping 0.0 :self-weight 0.0})
               (assoc :x [1.4 1.4] :v [0.0 0.0])
               (assoc :w [[0.0 0.0] [0.0 0.0]])
               (e/lock 0 true))
        s  (run-for s0 2)]
    (is (e/locked? s 0))
    (is (nil? (get-in s [:clicked-at 0])) "the locked unit kept its wiring")
    (is (= [0.0 0.0] (get-in s [:w 0])))
    (is (some? (get-in s [:clicked-at 1])) "the other unit still clicks")
    (testing "unlocking lets it click again"
      (let [s (run-for (e/lock s 0 false) 1)]
        (is (some? (get-in s [:clicked-at 0])))))))

(deftest locks-survive-a-new-wiring
  (let [s (-> (e/create 1) (e/lock 2 true) (e/reset 5))]
    (is (= #{2} (:locked s)))
    (is (= (:w (e/create 5)) (:w s)))))

(deftest settings-change-live-within-their-ranges
  (let [s (e/create 1)]
    (is (= 2.5 (get-in (e/set-param s :damping 2.5) [:params :damping])))
    (is (= 1.4 (get-in (e/set-param s :limit 9) [:params :limit])) "clamped below the end stop")
    (is (= 2.0 (get-in (e/set-param s :shake-kick 0) [:params :shake-kick])))
    (is (= s (e/set-param s :gain 100)) "only adjustable params change")
    (testing "a wider safe zone means fewer needles count as out"
      (let [s (assoc s :x [1.2 0.0 0.0 0.0])]
        (is (not (e/in-zone? s 0)))
        (is (e/in-zone? (e/set-param s :limit 1.3) 0))))))
