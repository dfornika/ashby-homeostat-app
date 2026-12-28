(ns homeostat.app
  "The app shell and UI: a frame loop driving the engine, and four dials."
  (:require [homeostat.engine :as engine]
            [homeostat.phone :as phone]
            [uix.core :refer [defui $ use-state use-effect use-ref]]
            [uix.dom]))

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

(defui dial [{:keys [index x end limit flashing? in-zone? on-kick]}]
  (let [zone (x->deg limit end)
        [nx ny] (polar 36 (x->deg x end))]
    ($ :button.dial
       {:class (str (when flashing? "flash ") (when-not in-zone? "out"))
        :aria-label (str "Unit " (inc index) ", tap to flick its needle")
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
          ($ :text.label {:x 0 :y 26 :text-anchor "middle"} (str (inc index)))))))

(defn- status-text [{:keys [stable? hunt-clicks]}]
  (let [clicks (str hunt-clicks (if (= 1 hunt-clicks) " click" " clicks"))]
    (if stable?
      (if (zero? hunt-clicks) "as first wired" (str "after " clicks))
      (str "Hunting · " clicks))))

(defui level-bubble
  "A small spirit level showing the tilt the needles feel."
  [{:keys [tilt-x tilt-y]}]
  ($ :svg.level {:viewBox "-20 -20 40 40" :aria-hidden true}
     ($ :circle.level-ring {:r 18})
     ($ :circle.level-centre {:r 3})
     ($ :circle.level-dot {:cx (* 15 tilt-x) :cy (* -15 tilt-y) :r 4})))

(defn- motion-text [status]
  (case status
    :live    "Tilt the phone to push the needles, or shake it."
    :none    "No motion sensor here, so use Shake."
    "Waiting for the motion sensor…"))

;; ---------------------------------------------------------------------------
;; App

(defn- new-seed [] (js/Date.now))

(def no-sensor-after-ms
  "How long to wait for a motion reading before showing the Shake button."
  2000)

(defui app []
  (let [[state set-state!]   (use-state #(engine/create (new-seed)))
        [motion set-motion!] (use-state :waiting)
        [tilt set-tilt!]     (use-state [0.0 0.0])
        ;; The frame loop reads the latest tilt without re-rendering for it.
        tilt-ref             (use-ref [0.0 0.0])
        level-y              (use-ref nil)
        last-clicks          (use-ref 0)
        {:keys [params x stable? clicks]} state]
    ;; Frame loop: step the engine by the real time between frames, with the
    ;; current tilt as a steady push.
    (use-effect
     (fn []
       (let [raf  (atom nil)
             last (atom nil)
             tick (fn tick [now]
                    (when-let [prev @last]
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
       (let [timer (js/setTimeout #(set-motion! (fn [m] (if (= m :waiting) :none m)))
                                  no-sensor-after-ms)
             stop  (phone/start-motion!
                    {:level-y          level-y
                     :on-first-reading #(set-motion! :live)
                     :on-tilt          (fn [tx ty]
                                         (reset! tilt-ref [tx ty])
                                         (set-tilt! [tx ty]))
                     :on-shake         (fn [strength]
                                         (set-state! #(engine/shake % strength)))})]
         #(do (js/clearTimeout timer) (stop))))
     [])
    ;; A short buzz each time a uniselector clicks.
    (use-effect
     (fn []
       (when (> clicks @last-clicks) (phone/buzz!))
       (reset! last-clicks clicks)
       js/undefined)
     [clicks])
    ($ :main.homeostat
       ($ :h1 "Pocket homeostat")
       ($ :div.dials
          (for [i (range (count x))]
            ($ dial {:key       i
                     :index     i
                     :x         (nth x i)
                     :end       (:end params)
                     :limit     (:limit params)
                     :flashing? (engine/flashing? state i)
                     :in-zone?  (engine/in-zone? state i)
                     :on-kick   (fn [unit amount]
                                  (set-state! #(engine/kick % unit amount)))})))
       ($ :p.status {:class (when stable? "stable")
                     :role "status"}
          (when stable? ($ :span.badge "Stable"))
          ($ :span (status-text state)))
       ($ :div.motion
          ($ level-bubble {:tilt-x (first tilt) :tilt-y (second tilt)})
          ($ :p.hint (motion-text motion)))
       ($ :p.hint "Tap a dial to flick its needle. When a needle stays outside "
          "the shaded zone, that unit rewires itself at random and the phone buzzes.")
       ($ :div.buttons
          (when (not= motion :live)
            ($ :button.action {:on-click #(set-state! engine/shake)} "Shake"))
          (when (= motion :live)
            ($ :button.action.quiet {:on-click #(reset! level-y nil)} "Set level here"))
          ($ :button.action {:on-click #(set-state! (fn [s] (engine/reset s (new-seed))))}
             "New wiring")))))

(defonce root
  (uix.dom/create-root (js/document.getElementById "root")))

(defn ^:export init []
  (uix.dom/render-root ($ app) root))
