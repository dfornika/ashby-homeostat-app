(ns homeostat.phone
  "Adapters between the phone and the engine: motion events in, haptic
  buzzes out. Both fall back quietly when the hardware isn't there, such as
  in a desktop browser.

  Motion comes from the browser's devicemotion events, which the Android
  WebView delivers without a permission prompt. (@capacitor/motion only
  wraps these same events, so it isn't used.)"
  (:require ["@capacitor/core" :refer [Capacitor]]
            ["@capacitor/haptics" :refer [Haptics ImpactStyle]]))

;; ---------------------------------------------------------------------------
;; Haptics

(defn buzz!
  "A short buzz, for a uniselector click. Does nothing where there's no
  vibration motor or the browser doesn't allow it."
  []
  (-> (.impact Haptics #js {:style (.-Medium ImpactStyle)})
      (.catch (fn [_] nil))))

(defn native? [] (.isNativePlatform Capacitor))

;; ---------------------------------------------------------------------------
;; Motion

(def gravity 9.81)

(def dead-zone
  "Tilt below this (about 3 degrees) counts as level, so a hand's wobble
  doesn't push the needles."
  0.05)

(def shake-threshold
  "Linear acceleration, in m/s², that counts as a shake."
  14.0)

(def shake-cooldown-ms 400)

(def smoothing
  "How much each motion reading moves the smoothed tilt (0 to 1)."
  0.15)

(defn- clamp [lo hi x] (max lo (min hi x)))

(defn- apply-dead-zone [t]
  (let [m (abs t)]
    (if (<= m dead-zone)
      0.0
      (clamp -1.0 1.0 (* (if (neg? t) -1.0 1.0) (/ (- m dead-zone) (- 1.0 dead-zone)))))))

(defn- num [x] (if (number? x) x 0.0))

(defn- gravity-reading
  "Unit gravity components [gx gy] from a devicemotion event, or nil."
  [^js e]
  (when-let [^js g (.-accelerationIncludingGravity e)]
    (let [x (num (.-x g)) y (num (.-y g)) z (num (.-z g))
          m (js/Math.hypot x y z)]
      (when (> m 1.0)
        [(/ x m) (/ y m)]))))

(defn- shake-strength
  "How hard the phone is being shaken in this event, in m/s². Uses the
  acceleration without gravity where the phone gives it, else how far the
  total is from 1 g."
  [^js e]
  (let [^js a (.-acceleration e)]
    (if (and a (number? (.-x a)))
      (js/Math.hypot (num (.-x a)) (num (.-y a)) (num (.-z a)))
      (when-let [^js g (.-accelerationIncludingGravity e)]
        (abs (- (js/Math.hypot (num (.-x g)) (num (.-y g)) (num (.-z g))) gravity))))))

(defn start-motion!
  "Listens to the phone's motion. Calls
    (on-tilt tilt-x tilt-y)  with each smoothed reading, each -1 to 1
    (on-shake strength)      when a shake starts, strength 1 to 2
    (on-first-reading)       once, when the sensor is shown to work.
  level-y is an atom holding the forward/back reading to treat as level;
  if it holds nil, the first reading sets it. Returns a function that stops
  listening."
  [{:keys [on-tilt on-shake on-first-reading level-y]}]
  (let [smoothed   (atom [0.0 0.0])
        last-shake (atom 0)
        seen?      (atom false)
        handler
        (fn [^js e]
          (when-let [[gx gy] (gravity-reading e)]
            (when-not @seen?
              (reset! seen? true)
              (on-first-reading))
            (when (nil? @level-y) (reset! level-y gy))
            ;; Right edge down gives a negative x reading, so flip it to make
            ;; right positive. Forward (top away from you) lowers y.
            (let [raw-x (- gx)
                  raw-y (- @level-y gy)
                  [sx sy] (swap! smoothed (fn [[sx sy]]
                                            [(+ sx (* smoothing (- raw-x sx)))
                                             (+ sy (* smoothing (- raw-y sy)))]))]
              (on-tilt (apply-dead-zone sx) (apply-dead-zone sy))))
          (when-let [s (shake-strength e)]
            (let [now (js/Date.now)]
              (when (and (> s shake-threshold)
                         (> (- now @last-shake) shake-cooldown-ms))
                (reset! last-shake now)
                (on-shake (clamp 1.0 2.0 (/ s shake-threshold)))))))]
    (.addEventListener js/window "devicemotion" handler)
    #(.removeEventListener js/window "devicemotion" handler)))

(defn motion-needs-permission?
  "True in browsers that only share motion after a tap and a yes, such as
  Safari on iOS. Android's WebView and Chrome don't ask."
  []
  (and (exists? js/DeviceMotionEvent)
       (fn? (.-requestPermission js/DeviceMotionEvent))))

(defn request-motion-permission!
  "Asks for the motion sensor where the browser needs it. Must run from a
  tap. Returns a promise of true when motion events may flow."
  []
  (if (motion-needs-permission?)
    (-> (.requestPermission js/DeviceMotionEvent)
        (.then #(= % "granted"))
        (.catch (fn [_] false)))
    (js/Promise.resolve true)))
