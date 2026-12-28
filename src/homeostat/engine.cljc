(ns homeostat.engine
  "A toy model of W. Ross Ashby's homeostat.

  Plain data in, plain data out: no timers, no DOM, no sensors.

  Each unit has a needle at position x with velocity v. Every unit pushes
  on every other through a weight matrix w, where (get-in w [i j]) is how
  hard unit j pushes unit i. A unit's weight on itself is fixed and
  negative, so a lone unit settles back to the centre.

  Each needle is a damped spring fed by the others:

      a_i = gain * (sum_j w_ij x_j) - damping * v_i + d_i

  When a needle stays outside its safe zone (|x| > limit) for longer than
  the dwell time, that unit's uniselector clicks: it picks new random
  input weights for that unit (its row of w, except its own fixed weight).
  The units keep clicking until every needle settles. That is Ashby's
  ultrastability.

  The random generator is seeded and lives in the state, so a run is
  repeatable and gives the same numbers on the JVM and in JavaScript.")

;; ---------------------------------------------------------------------------
;; Seeded random numbers (mulberry32), portable between Clojure and CLJS.

(defn- u32
  "Wraps an integer to an unsigned 32-bit value."
  [x]
  #?(:clj  (bit-and (long x) 0xffffffff)
     :cljs (unsigned-bit-shift-right x 0)))

(defn- mul32
  "32-bit integer multiply, like JavaScript's Math.imul, as unsigned."
  [a b]
  #?(:clj  (u32 (unchecked-multiply (long a) (long b)))
     :cljs (u32 (js/Math.imul a b))))

(defn- next-random
  "Returns [r seed'] where r is a double in [0, 1)."
  [seed]
  (let [t  (u32 (+ seed 0x6D2B79F5))
        r  (mul32 (bit-xor t (unsigned-bit-shift-right t 15)) (bit-or t 1))
        r  (u32 (bit-xor r (u32 (+ r (mul32 (bit-xor r (unsigned-bit-shift-right r 7))
                                           (bit-or r 61))))))
        r  (u32 (bit-xor r (unsigned-bit-shift-right r 14)))]
    [(/ (double r) 4294967296.0) t]))

(defn- random-weights
  "Returns [weights seed'], n doubles uniform in [-1, 1)."
  [seed n]
  (loop [seed seed, acc []]
    (if (= n (count acc))
      [acc seed]
      (let [[r seed'] (next-random seed)]
        (recur seed' (conj acc (- (* 2.0 r) 1.0)))))))

;; ---------------------------------------------------------------------------
;; Parameters

(def default-params
  {:units       4
   :self-weight -1.0   ; each unit's fixed pull back towards its own centre
   :gain        6.0    ; scales the weights into needle acceleration
   :damping     1.6    ; friction on each needle
   :limit       1.0    ; edge of the safe zone
   :end         1.5    ; end stop of the dial
   :dwell       0.4    ; seconds out of the zone before a uniselector clicks
   :stable-after 3.0   ; seconds with every needle in its zone to call it stable
   :tilt-gain   6.0    ; push on each needle per unit of tilt (1.0 is on its side)
   :shake-kick  6.0    ; velocity a shake gives each needle, in a random direction
   :max-substep (/ 1.0 240.0)
   :max-dt      0.1})  ; longer frame gaps (a backgrounded app) are cut to this

;; ---------------------------------------------------------------------------
;; State

(defn- wiring
  "A fresh random weight matrix, with the fixed self weight on the diagonal."
  [seed {:keys [units self-weight]}]
  (loop [i 0, seed seed, rows []]
    (if (= i units)
      [rows seed]
      (let [[ws seed'] (random-weights seed units)]
        (recur (inc i) seed' (conj rows (assoc ws i self-weight)))))))

(defn- seed->u32
  "Turns any integer seed into a usable generator state."
  [seed]
  (u32 (+ (mul32 (u32 seed) 0x9E3779B1) 0x3C6EF372)))

(defn create
  "A new homeostat from an integer seed: random wiring, and needles still
  but scattered across the dial, so it starts by hunting.
  Optional params override default-params."
  ([seed] (create seed {}))
  ([seed params]
   (let [params      (merge default-params params)
         n           (:units params)
         [w rng]     (wiring (seed->u32 seed) params)
         [xs rng]    (random-weights rng n)
         zeros       (vec (repeat n 0.0))]
     {:params     params
      :t          0.0
      :x          (mapv #(* 0.9 (:end params) %) xs)
      :v          zeros
      :w          w
      :out-time   zeros
      :clicked-at (vec (repeat n nil))
      :clicks     0          ; all uniselector clicks since create or reset
      :hunt-clicks 0         ; clicks in the latest hunt for stability
      :calm-time  0.0        ; seconds every needle has been in its zone
      :stable?    false      ; every needle has been calm for :stable-after
      :settled?   false      ; became stable since the latest click
      :locked     #{}        ; units whose uniselector is switched off
      :rng        rng})))

(defn reset
  "A fresh start from a new seed: every unit gets new wiring. Keeps the
  current params and which uniselectors are locked."
  [state seed]
  (assoc (create seed (:params state)) :locked (:locked state #{})))

(defn lock
  "Locks or unlocks unit's uniselector. A locked unit keeps its current
  input weights however far its needle goes, as in Ashby's experiments
  where he held some uniselectors fixed."
  [state unit locked?]
  (-> state
      (update :locked (fnil (if locked? conj disj) #{}) unit)
      (assoc-in [:out-time unit] 0.0)))

(defn locked? [state unit] (contains? (:locked state) unit))

(def adjustable
  "The params that can change while the homeostat runs, with their ranges."
  {:damping    [0.4 3.0]
   :limit      [0.5 1.4]
   :shake-kick [2.0 12.0]})

(defn set-param
  "Changes one adjustable param while running, clamped to its range."
  [state k value]
  (if-let [[lo hi] (adjustable k)]
    (assoc-in state [:params k] (max lo (min hi (double value))))
    state))

(defn kick
  "Flicks one unit's needle: adds amount to its velocity."
  [state unit amount]
  (update-in state [:v unit] + amount))

(defn shake
  "Kicks every needle by :shake-kick (times strength, default 1) in a
  random direction, using the state's own random generator."
  ([state] (shake state 1.0))
  ([state strength]
   (let [{:keys [units shake-kick]} (:params state)
         [rs rng] (random-weights (:rng state) units)]
     (-> state
         (assoc :rng rng)
         (update :v (fn [v]
                      (mapv (fn [vi r] (+ vi (* strength shake-kick (if (neg? r) -1.0 1.0))))
                            v rs)))))))

(defn tilt-disturbance
  "Turns a tilt into a steady push on each needle, for step.

  tilt-x is left (-) to right (+), tilt-y is back (-) to forward (+), each
  from -1 to 1 (1 is the phone on its side). Tilting left or right pushes
  every needle that way. Tilting forward or back pushes the top row of dials
  one way and the bottom row the other. Units are laid out in rows of two:
  0 1 on top, 2 3 below."
  [params tilt-x tilt-y]
  (let [{:keys [units tilt-gain]} params]
    (mapv (fn [i]
            (let [row-sign (if (< i 2) 1.0 -1.0)]
              (* tilt-gain (+ tilt-x (* row-sign tilt-y)))))
          (range units))))

;; ---------------------------------------------------------------------------
;; Stepping

(defn- clamp [lo hi x] (max lo (min hi x)))

(defn- substep
  "Advances the needles by dt (semi-implicit Euler)."
  [{:keys [params x v w] :as state} dt disturbance]
  (let [{:keys [gain damping end]} params
        n  (count x)
        v' (mapv (fn [i]
                   (let [row  (nth w i)
                         push (loop [j 0, acc 0.0]
                                (if (= j n)
                                  acc
                                  (recur (inc j) (+ acc (* (nth row j) (nth x j))))))
                         d    (if disturbance (nth disturbance i 0.0) 0.0)
                         a    (+ (* gain push) (- (* damping (nth v i))) d)]
                     (+ (nth v i) (* a dt))))
                 (range n))
        xs (mapv (fn [i] (+ (nth x i) (* (nth v' i) dt))) (range n))
        ;; At an end stop the needle stops dead.
        x' (mapv #(clamp (- end) end %) xs)
        v' (mapv (fn [i] (if (= (nth xs i) (nth x' i)) (nth v' i) 0.0)) (range n))]
    (assoc state :x x' :v v')))

(defn- rewire-unit
  "Clicks unit i's uniselector: new random inputs, own weight unchanged."
  [{:keys [params rng t] :as state} i]
  (let [[ws rng'] (random-weights rng (:units params))
        row       (assoc ws i (:self-weight params))]
    (-> state
        (assoc :rng rng')
        (assoc-in [:w i] row)
        (assoc-in [:out-time i] 0.0)
        (assoc-in [:clicked-at i] t)
        (update :clicks inc)
        (update :hunt-clicks (fn [c] (if (:settled? state) 1 (inc c))))
        (assoc :stable? false :settled? false))))

(defn- uniselectors
  "Updates each unit's time out of its zone, and clicks the ones that have
  been out longer than the dwell time."
  [{:keys [params x] :as state} dt]
  (let [{:keys [limit dwell]} params]
    (reduce
     (fn [s i]
       (if (and (> (abs (nth x i)) limit) (not (locked? s i)))
         (let [s (update-in s [:out-time i] + dt)]
           (if (>= (get-in s [:out-time i]) dwell)
             (rewire-unit s i)
             s))
         (assoc-in s [:out-time i] 0.0)))
     state
     (range (count x)))))

(defn- calm
  "Tracks how long every needle has been in its zone."
  [{:keys [params x] :as state} dt]
  (let [{:keys [limit stable-after]} params]
    (if (every? #(<= (abs %) limit) x)
      (let [c       (+ (:calm-time state) dt)
            stable? (>= c stable-after)]
        (assoc state
               :calm-time c
               :stable? stable?
               :settled? (or (:settled? state) stable?)))
      (assoc state :calm-time 0.0 :stable? false))))

(defn step
  "Advances the homeostat by dt seconds. disturbance, if given, is a vector
  of extra accelerations, one per unit (a tilt is a steady one)."
  ([state dt] (step state dt nil))
  ([state dt disturbance]
   (let [{:keys [max-dt max-substep]} (:params state)
         dt (clamp 0.0 max-dt dt)]
     (if (zero? dt)
       state
       (let [n   (max 1 (long (Math/ceil (/ dt max-substep))))
             sub (/ dt n)]
         (loop [k 0, s state]
           (if (= k n)
             s
             (recur (inc k)
                    (-> s
                        (substep sub disturbance)
                        (uniselectors sub)
                        (calm sub)
                        (update :t + sub))))))))))

(defn in-zone?
  "True when unit i's needle is inside its safe zone."
  [state i]
  (<= (abs (get-in state [:x i])) (get-in state [:params :limit])))

(defn flashing?
  "True for a short while after unit i's uniselector clicked."
  ([state i] (flashing? state i 0.35))
  ([state i seconds]
   (when-let [at (get-in state [:clicked-at i])]
     (< (- (:t state) at) seconds))))
