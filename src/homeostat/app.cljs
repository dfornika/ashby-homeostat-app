(ns homeostat.app
  "The app shell and UI: a frame loop driving the engine, and four dials."
  (:require [homeostat.engine :as engine]
            [uix.core :refer [defui $ use-state use-effect]]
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

;; ---------------------------------------------------------------------------
;; App

(defn- new-seed [] (js/Date.now))

(defui app []
  (let [[state set-state!] (use-state #(engine/create (new-seed)))
        {:keys [params x stable?]} state]
    ;; Frame loop: step the engine by the real time between frames.
    (use-effect
     (fn []
       (let [raf  (atom nil)
             last (atom nil)
             tick (fn tick [now]
                    (when-let [prev @last]
                      (let [dt (/ (- now prev) 1000)]
                        (set-state! #(engine/step % dt))))
                    (reset! last now)
                    (reset! raf (js/requestAnimationFrame tick)))]
         (reset! raf (js/requestAnimationFrame tick))
         #(js/cancelAnimationFrame @raf)))
     [])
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
       ($ :p.hint "Tap a dial to flick its needle. When a needle stays outside "
          "the shaded zone, that unit rewires itself at random.")
       ($ :button.rewire {:on-click #(set-state! (fn [s] (engine/reset s (new-seed))))}
          "New wiring"))))

(defonce root
  (uix.dom/create-root (js/document.getElementById "root")))

(defn ^:export init []
  (uix.dom/render-root ($ app) root))
