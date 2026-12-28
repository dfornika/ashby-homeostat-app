(ns homeostat.app
  "The phone app: a full-screen homeostat."
  (:require [homeostat.ui :as ui]
            [uix.core :refer [defui $]]
            [uix.dom]))

(defui app []
  (let [{:keys [state kick!] :as h} (ui/use-homeostat)]
    ($ :main.homeostat
       ($ :h1 "Pocket homeostat")
       ($ ui/dials {:state state :on-kick kick!})
       ($ ui/status-line {:state state})
       ($ :p.hint "Tap a dial to flick its needle. When a needle stays outside "
          "the shaded zone, that unit rewires itself at random and the phone buzzes.")
       ($ ui/controls h))))

(defonce root
  (uix.dom/create-root (js/document.getElementById "root")))

(defn ^:export init []
  (uix.dom/render-root ($ app) root))
