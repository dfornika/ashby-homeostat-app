(ns homeostat.app
  "Milestone 1: a placeholder page that proves the build pipeline.
  The homeostat engine arrives in milestone 2."
  (:require ["@capacitor/core" :refer [Capacitor]]
            [uix.core :refer [defui $ use-state]]
            [uix.dom]))

(defui dial
  "A single static dial, standing in for the four live ones to come."
  [{:keys [angle]}]
  ($ :svg.dial {:viewBox "-50 -50 100 100" :aria-hidden true}
     ($ :circle {:r 45})
     ($ :line {:x1 0 :y1 0 :x2 0 :y2 -38
               :transform (str "rotate(" angle ")")})))

(defui app []
  (let [[angle set-angle!] (use-state 0)]
    ($ :<>
       ($ :h1 "Pocket homeostat")
       ($ dial {:angle angle})
       ($ :p.placeholder
          "Four self-steadying units will live here. For now, this page only "
          "proves that the app builds and installs.")
       ($ :button {:on-click #(set-angle! (fn [_] (- (rand-int 120) 60)))}
          "Nudge the needle")
       ($ :p.platform (str "Running on: " (.getPlatform Capacitor))))))

(defonce root
  (uix.dom/create-root (js/document.getElementById "root")))

(defn ^:export init []
  (uix.dom/render-root ($ app) root))
