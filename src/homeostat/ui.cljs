(ns homeostat.ui
  "UIx pieces shared by the phone app and the web page: the dials, the
  spirit level, the status line, and a hook that runs the homeostat."
  (:require [homeostat.engine :as engine]
            [homeostat.phone :as phone]
            [uix.core :refer [defui $ use-state use-effect use-ref use-callback]]))

;; ---------------------------------------------------------------------------
;; Dial geometry

(def sweep
  "Degrees either side of straight up that the needle can swing to."
  135)

(defn- x->deg [x end] (* sweep (/ x end)))

(defn- polar [r deg]
  (let [rad (* (/ js/Math.PI 180) (- deg 90))]
    [(* r (js/Math.cos rad)) (* r (js/Math.sin rad))]))

(defn- arc-path
  "SVG path for an arc of radius r between two angles (0 is straight up)."
  [r from to]
  (let [[x1 y1] (polar r from)
        [x2 y2] (polar r to)
        large   (if (> (- to from) 180) 1 0)]
    (str "M " x1 " " y1 " A " r " " r " 0 " large " 1 " x2 " " y2)))

(def kick-size
  "How hard a tap flicks a needle (added to its velocity)."
  5.0)

;; ---------------------------------------------------------------------------
;; Pieces

(defui dial [{:keys [index x end limit flashing? in-zone? locked? on-kick]}]
  (let [zone    (x->deg limit end)
        [nx ny] (polar 36 (x->deg x end))]
    ($ :button.dial
       {:class (str (when flashing? "flash ") (when-not in-zone? "out ") (when locked? "locked"))
        :aria-label (str "Unit " (inc index) (when locked? ", uniselector locked")
                         ", tap to flick its needle")
        :on-pointer-down
        (fn [^js e]
          (.preventDefault e)
          ;; Tap the left half to flick left, the right half to flick right.
          (let [rect (.getBoundingClientRect (.-currentTarget e))
                mid  (+ (.-left rect) (/ (.-width rect) 2))]
            (on-kick index (if (< (.-clientX e) mid) (- kick-size) kick-size))))}
       ($ :svg {:viewBox "-50 -50 100 100" :aria-hidden true}
          ($ :path.track {:d (arc-path 42 (- sweep) sweep)})
          ($ :path.zone {:d (arc-path 42 (- zone) zone)})
          ($ :line.needle {:x1 0 :y1 0 :x2 nx :y2 ny})
          ($ :circle.hub {:r 4})
          ($ :text.label {:x 0 :y 26 :text-anchor "middle"}
             (str (inc index) (when locked? " · locked")))))))

;; ---------------------------------------------------------------------------
;; Wiring view

(def ^:private centres
  "Dial centres in the wiring overlay's 100 x 100 box, for units 0 to 3."
  [[25 25] [75 25] [25 75] [75 75]])

(defn- link-path
  "A curve from unit j's dial to unit i's, bent to one side, so the two
  directions between a pair of units draw as two separate curves.
  Returns [path-d dot-x dot-y], the dot sitting near the pushed unit."
  [j i]
  (let [[x1 y1] (nth centres j)
        [x2 y2] (nth centres i)
        dx (- x2 x1) dy (- y2 y1)
        len (js/Math.hypot dx dy)
        ;; perpendicular, always to the left of the direction of travel
        bend 7
        cx (+ (/ (+ x1 x2) 2) (* bend (/ (- dy) len)))
        cy (+ (/ (+ y1 y2) 2) (* bend (/ dx len)))
        ;; a point 80% along the quadratic curve
        t 0.8, u (- 1 t)
        px (+ (* u u x1) (* 2 u t cx) (* t t x2))
        py (+ (* u u y1) (* 2 u t cy) (* t t y2))]
    [(str "M " x1 " " y1 " Q " cx " " cy " " x2 " " y2) px py]))

(defui wiring
  "The weights drawn over the dials: one curve for each unit pushing
  another, thicker for a stronger push, one colour for pushing the same
  way and another for pushing the opposite way."
  [{:keys [state]}]
  (let [w (:w state)
        n (count w)]
    ($ :svg.wiring {:viewBox "0 0 100 100" :preserveAspectRatio "none" :aria-hidden true}
       (for [i (range n), j (range n) :when (not= i j)]
         (let [wij          (get-in w [i j])
               [d px py]    (link-path j i)
               cls          (str (if (neg? wij) "neg" "pos")
                                 (when (engine/flashing? state i 0.8) " fresh"))]
           ($ :g {:key (str j "-" i) :class cls}
              ($ :path {:d d :style {:stroke-width (+ 0.5 (* 5 (abs wij)))}})
              ($ :circle {:cx px :cy py :r (+ 0.8 (* 1.4 (abs wij)))})))))))

(def ^:private swipe-px 50)

(defui dials
  "The four dials in a 2 x 2 grid, with the wiring drawn over them when
  wiring? is on. With swipe?, swiping up shows the wiring and down hides it."
  [{:keys [state on-kick wiring? set-wiring! swipe?]}]
  (let [{:keys [params x]} state
        start-y (use-ref nil)]
    ($ :div.dials
       {:class (str (when wiring? "wiring-on ") (when swipe? "swipeable"))
        :on-pointer-down (when swipe? (fn [^js e] (reset! start-y (.-clientY e))))
        :on-pointer-up   (when swipe?
                           (fn [^js e]
                             (when-let [y0 @start-y]
                               (let [dy (- (.-clientY e) y0)]
                                 (cond (< dy (- swipe-px)) (set-wiring! true)
                                       (> dy swipe-px)     (set-wiring! false))))
                             (reset! start-y nil)))}
       (when wiring? ($ wiring {:state state}))
       (for [i (range (count x))]
         ($ dial {:key       i
                  :index     i
                  :x         (nth x i)
                  :end       (:end params)
                  :limit     (:limit params)
                  :flashing? (engine/flashing? state i)
                  :in-zone?  (engine/in-zone? state i)
                  :locked?   (engine/locked? state i)
                  :on-kick   on-kick})))))

(defui level-bubble
  "A small spirit level showing the tilt the needles feel."
  [{:keys [tilt-x tilt-y]}]
  ($ :svg.level {:viewBox "-20 -20 40 40" :aria-hidden true}
     ($ :circle.level-ring {:r 18})
     ($ :circle.level-centre {:r 3})
     ($ :circle.level-dot {:cx (* 15 tilt-x) :cy (* -15 tilt-y) :r 4})))

(defn- status-text [{:keys [stable? hunt-clicks]}]
  (let [clicks (str hunt-clicks (if (= 1 hunt-clicks) " click" " clicks"))]
    (if stable?
      (if (zero? hunt-clicks) "as first wired" (str "after " clicks))
      (str "Hunting · " clicks))))

(defui status-line [{:keys [state]}]
  (let [stable? (:stable? state)]
    ($ :p.status {:class (when stable? "stable") :role "status"}
       (when stable? ($ :span.badge "Stable"))
       ($ :span (status-text state)))))

(defn motion-text [status]
  (case status
    :live    "Tilt the phone to push the needles, or shake it."
    :none    "No motion sensor here, so use Shake."
    :ask     "This browser asks before sharing the motion sensor."
    "Waiting for the motion sensor…"))

;; ---------------------------------------------------------------------------
;; The hook that runs it all

(def no-sensor-after-ms
  "How long to wait for a motion reading before calling it absent."
  2000)

(defn- new-seed [] (js/Date.now))

(defn use-homeostat
  "Runs a homeostat: the frame loop, the motion sensor and a buzz on each
  click. Returns the engine state and the ways to act on it:
    :state :motion (:ask :waiting :live or :none) :tilt [x y]
    :kick! :shake! :rewire! :set-level! :enable-motion!"
  []
  (let [ask?                 (phone/motion-needs-permission?)
        [state set-state!]   (use-state #(engine/create (new-seed)))
        [motion set-motion!] (use-state (if ask? :ask :waiting))
        [listening? set-listening!] (use-state (not ask?))
        [tilt set-tilt!]     (use-state [0.0 0.0])
        [paused? set-paused!] (use-state false)
        [wiring? set-wiring!] (use-state false)
        paused-ref           (use-ref false)
        ;; The frame loop reads the latest tilt without re-rendering for it.
        tilt-ref             (use-ref [0.0 0.0])
        level-y              (use-ref nil)
        last-clicks          (use-ref 0)
        clicks               (:clicks state)]
    ;; Frame loop: step the engine by the real time between frames, with the
    ;; current tilt as a steady push.
    (use-effect
     (fn []
       (let [raf  (atom nil)
             last (atom nil)
             tick (fn tick [now]
                    (when-let [prev (when-not @paused-ref @last)]
                      (let [dt      (/ (- now prev) 1000)
                            [tx ty] @tilt-ref]
                        (set-state!
                         (fn [s]
                           (engine/step s dt (when (or (not= 0 tx) (not= 0 ty))
                                               (engine/tilt-disturbance (:params s) tx ty)))))))
                    (reset! last now)
                    (reset! raf (js/requestAnimationFrame tick)))]
         (reset! raf (js/requestAnimationFrame tick))
         #(js/cancelAnimationFrame @raf)))
     [])
    ;; Motion sensor: tilt and shake.
    (use-effect
     (fn []
       (if-not listening?
         js/undefined
         (let [timer (js/setTimeout #(set-motion! (fn [m] (if (= m :waiting) :none m)))
                                    no-sensor-after-ms)
               stop  (phone/start-motion!
                      {:level-y          level-y
                       :on-first-reading #(set-motion! :live)
                       :on-tilt          (fn [tx ty]
                                           (reset! tilt-ref [tx ty])
                                           (set-tilt! [tx ty]))
                       :on-shake         (fn [strength]
                                           (when-not @paused-ref
                                             (set-state! #(engine/shake % strength))))})]
           #(do (js/clearTimeout timer) (stop)))))
     [listening?])
    ;; A short buzz each time a uniselector clicks.
    (use-effect
     (fn []
       (when (> clicks @last-clicks) (phone/buzz!))
       (reset! last-clicks clicks)
       js/undefined)
     [clicks])
    {:state          state
     :motion         motion
     :tilt           tilt
     :paused?        paused?
     :set-paused!    (fn [p?] (reset! paused-ref p?) (set-paused! p?))
     :wiring?        wiring?
     :set-wiring!    set-wiring!
     :set-param!     (fn [k v] (set-state! #(engine/set-param % k v)))
     :toggle-lock!   (fn [unit] (set-state! #(engine/lock % unit (not (engine/locked? % unit)))))
     :kick!          (use-callback (fn [unit amount] (set-state! #(engine/kick % unit amount))) [])
     :shake!         #(set-state! (fn [s] (if @paused-ref s (engine/shake s))))
     :rewire!        #(set-state! (fn [s] (engine/reset s (new-seed))))
     :set-level!     #(reset! level-y nil)
     :enable-motion! (fn []
                       (-> (phone/request-motion-permission!)
                           (.then (fn [granted?]
                                    (if granted?
                                      (do (set-motion! :waiting) (set-listening! true))
                                      (set-motion! :none))))))}))

(defn- fmt [x] (.toFixed (js/Number x) 2))

(defui slider [{:keys [label k state set-param! step]}]
  (let [[lo hi] (engine/adjustable k)
        v       (get-in state [:params k])]
    ($ :label.setting
       ($ :span.setting-name label)
       ($ :input {:type "range" :min lo :max hi :step (or step 0.05) :value v
                  :on-change #(set-param! k (js/parseFloat (.. % -target -value)))})
       ($ :span.readout (fmt v)))))

(defui settings-panel
  "Damping, safe zone, shake strength, pause, locks and a new wiring."
  [{:keys [state set-param! paused? set-paused! toggle-lock! rewire!]}]
  ($ :div.settings
     ($ slider {:label "Damping" :k :damping :state state :set-param! set-param!})
     ($ slider {:label "Safe zone" :k :limit :state state :set-param! set-param!})
     ($ slider {:label "Shake strength" :k :shake-kick :state state :set-param! set-param! :step 0.5})
     ($ :div.setting.locks
        ($ :span.setting-name "Lock uniselector")
        (for [i (range (count (:x state)))]
          ($ :label.lock {:key i}
             ($ :input {:type "checkbox"
                        :checked (engine/locked? state i)
                        :on-change #(toggle-lock! i)})
             (str " " (inc i)))))
     ($ :div.buttons
        ($ :button.action {:on-click #(set-paused! (not paused?))}
           (if paused? "Resume" "Pause"))
        ($ :button.action {:on-click rewire!} "New wiring"))))

(defui controls
  "The spirit level, motion hint and buttons under the dials, and the
  settings sheet when it's open."
  [{:keys [motion tilt shake! rewire! set-level! enable-motion! wiring? set-wiring! paused?]
    :as h}]
  (let [[open? set-open!] (use-state false)]
    ($ :<>
       ($ :div.motion
          ($ level-bubble {:tilt-x (first tilt) :tilt-y (second tilt)})
          ($ :p.hint (if paused? "Paused." (motion-text motion))))
       ($ :div.buttons
          (when (= motion :ask)
            ($ :button.action {:on-click enable-motion!} "Use motion sensor"))
          (when (not= motion :live)
            ($ :button.action {:on-click shake!} "Shake"))
          (when (= motion :live)
            ($ :button.action.quiet {:on-click set-level!} "Set level here"))
          ($ :button.action {:on-click #(set-wiring! (not wiring?))
                             :aria-pressed wiring?}
             (if wiring? "Hide wiring" "Show wiring"))
          ($ :button.action {:on-click #(set-open! (not open?))
                             :aria-expanded open?}
             (if open? "Close settings" "Settings"))
          (when-not open?
            ($ :button.action {:on-click rewire!} "New wiring")))
       (when wiring?
         ($ :p.hint.wiring-key
            "Each curve is one unit pushing another, ending in a dot at the unit it
             pushes. Thicker is stronger. "
            ($ :span.pos-key "Warm") " pushes the same way, "
            ($ :span.neg-key "cool") " the opposite way. Curves into a unit that
             just rewired flash."))
       (when open? ($ settings-panel h)))))
