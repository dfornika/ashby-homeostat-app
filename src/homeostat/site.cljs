(ns homeostat.site
  "The web page: the homeostat running in the browser, set in an
  explanation of what it is and what to watch for. Styled like the
  intro_to_cybernetics companion site, with Tufte CSS."
  (:require ["katex" :as katex-module]
            [homeostat.engine :as engine]
            [homeostat.ui :as ui]
            [uix.core :refer [defui $ use-state use-effect use-ref]]
            [uix.dom]))

;; ---------------------------------------------------------------------------
;; Tufte pieces

(defui sidenote [{:keys [id children]}]
  ($ :<>
     ($ :label.margin-toggle.sidenote-number {:html-for id})
     ($ :input.margin-toggle {:type "checkbox" :id id})
     ($ :span.sidenote children)))

(defui marginnote [{:keys [id children]}]
  ($ :<>
     ($ :label.margin-toggle {:html-for id} "⊕")
     ($ :input.margin-toggle {:type "checkbox" :id id})
     ($ :span.marginnote children)))

;; KaTeX may arrive as the API itself or wrapped as an ES module default.
(def ^:private katex
  (or (.-default ^js katex-module) katex-module))

(defui tex
  "Math typeset by KaTeX. KaTeX writes into the element itself, and React
  leaves it alone because it gives the element no children."
  [{:keys [s display?]}]
  ($ (if display? :div.math-display :span.math)
     {:ref (fn [el]
             (when el
               (.render ^js katex s el #js {:displayMode display? :throwOnError false}))
             nil)}))

(defn- m [s] ($ tex {:s s}))

;; ---------------------------------------------------------------------------
;; The live demo

(defn- native-fullscreen?
  "True where the browser can make one element fill the screen. iPhone
  Safari can't, so there the demo covers the page instead."
  []
  (and (exists? js/document.fullscreenEnabled) js/document.fullscreenEnabled))

(defn- fullscreen-element [] (.-fullscreenElement js/document))

(defn- use-full-screen
  "Full screen for the element in ref: [full? toggle!]. Uses the Fullscreen
  API where there is one, else a fixed overlay. Esc leaves either way."
  [ref]
  (let [[full? set-full!]       (use-state false)
        [overlay? set-overlay!] (use-state false)]
    ;; Keep in step with the browser, which can leave full screen by itself
    ;; (Esc, the back gesture).
    (use-effect
     (fn []
       (let [on-change #(set-full! (some? (fullscreen-element)))]
         (.addEventListener js/document "fullscreenchange" on-change)
         #(.removeEventListener js/document "fullscreenchange" on-change)))
     [])
    ;; Esc closes the overlay, and the page behind it stops scrolling.
    (use-effect
     (fn []
       (if-not overlay?
         js/undefined
         (let [on-key (fn [^js e] (when (= "Escape" (.-key e)) (set-overlay! false)))
               body   (.-body js/document)]
           (.add (.-classList body) "demo-overlay-open")
           (.addEventListener js/document "keydown" on-key)
           #(do (.remove (.-classList body) "demo-overlay-open")
                (.removeEventListener js/document "keydown" on-key)))))
     [overlay?])
    [(or full? overlay?)
     (fn []
       (cond
         overlay?          (set-overlay! false)
         (fullscreen-element) (.exitFullscreen js/document)
         (native-fullscreen?)
         (-> (.requestFullscreen @ref)
             (.catch (fn [_] (set-overlay! true))))
         :else             (set-overlay! true)))
     overlay?]))

(defui demo []
  (let [{:keys [state kick! wiring? set-wiring!] :as h} (ui/use-homeostat)
        ref                         (use-ref nil)
        [full? toggle! overlay?]    (use-full-screen ref)]
    ($ :figure.demo {:ref ref
                     :class (str (when full? "full ") (when overlay? "overlay"))}
       ($ marginnote {:id "mn-demo"}
          "Tap the left or right half of a dial to flick its needle that way. "
          "On a phone, tilt it for a steady push or shake it for a knock. "
          "When a needle stays outside its shaded zone for "
          (get-in state [:params :dwell]) " s, that unit rewires itself at "
          "random: the dial flashes, and on a phone it buzzes.")
       ($ :div.demo-bar
          ($ :button.action.quiet.full-toggle
             {:on-click toggle!
              :aria-pressed full?}
             (if full? "Exit full screen" "Full screen")))
       ($ ui/dials {:state state :on-kick kick! :wiring? wiring? :set-wiring! set-wiring!})
       ($ ui/status-line {:state state})
       ($ ui/controls h))))

;; ---------------------------------------------------------------------------
;; The page

(def ^:private p engine/default-params)

(defui page []
  ($ :article
     ($ :h1 "The pocket homeostat")
     ($ :p.subtitle "A live model of W. Ross Ashby’s homeostat, and what it shows")

     ($ :section
        ($ :p
           ($ :span.newthought "In 1948 Ross Ashby")
           ", a British psychiatrist with a taste for machinery, built a box of four
            linked units that he called the homeostat. Each unit had a magnet that
            swung on a pivot, and every unit’s swing was wired into the others.
            Knock one and they all move. Left alone, they either settle down
            together or run off to the ends of their travel."
           ($ sidenote {:id "sn-brain"}
              "Ashby described the machine and the ideas behind it in "
              ($ :em "Design for a Brain") " (1952), and came back to them in "
              ($ :em "An Introduction to Cybernetics") " (1956)."))
        ($ :p "What made it remarkable was what happened when they ran off. Each unit
               could change its own wiring, at random, whenever it was pushed too
               far. It kept doing so until the four found an arrangement that held
               steady. Nobody told the machine what the right wiring was. It found
               one by trial and error, and if you changed the rules on it, it found
               another.")
        ($ :p "The model below is a small version of that machine. It runs the same
               code as the pocket homeostat app for Android."))

     ($ :section
        ($ :h2 "Try it")
        ($ demo)
        ($ :p "The four dials are the four units. The shaded arc on each dial is
               its safe zone. When every needle has stayed inside its zone for "
           (:stable-after p) " seconds, the line under the dials says it is stable,
            and how many rewirings it took to get there."))

     ($ :section
        ($ :h2 "Springs and coupling")
        ($ :p "Think of each needle as a weight on a spring. Pull it aside and it swings
               back towards the middle, overshoots, and slowly comes to rest, because
               a little friction takes energy out of each swing. On its own, every
               unit is stable.")
        ($ :p "But the units are coupled. Each needle also feels a push from every
               other needle, in proportion to how far that needle is from the middle.
               For unit " (m "i") ", the acceleration of its needle is"
           ($ sidenote {:id "sn-toy"}
              "This is a toy, not a model of Ashby’s circuits. The constants were
               tuned by feel: the gain is " (:gain p) ", the friction "
              (:damping p) ", and each unit’s pull on itself is "
              (:self-weight p) "."))
        ($ tex {:display? true
                :s "\\ddot{x}_i = g \\sum_j w_{ij}\\, x_j \\;-\\; k\\, \\dot{x}_i \\;+\\; d_i"})
        ($ :p "where " (m "x_j") " is where needle " (m "j") " points, "
           (m "w_{ij}") " is how hard unit " (m "j") " pushes unit " (m "i") ", "
           (m "k") " is the friction and " (m "d_i") " is any outside push, such as
            a tilt. Each unit’s weight on itself, " (m "w_{ii}") ", is fixed and
            negative: that is the spring.")
        ($ :p "Whether the four settle depends entirely on the weights. Some wirings
               damp a knock out, because the pushes between units cancel more than
               they add. Others feed it round and round until the needles hit their
               end stops. If you tap one dial and watch the others move, you are
               watching the coupling."))

     ($ :section
        ($ :h2 "The safe zone and the uniselector")
        ($ :p "Ashby gave each unit a "
           ($ :em "uniselector") ", a stepping switch of the kind telephone exchanges
            used, whose positions held sets of connection strengths chosen at
            random. If a unit’s needle went too far from the middle, the switch
            stepped on, and that unit’s inputs changed to the next random set."
           ($ sidenote {:id "sn-essential"}
              "Ashby called quantities like these, the ones that must stay within
               limits for a system to survive, its "
              ($ :em "essential variables") ". Body temperature and blood sugar are
               his examples from biology."))
        ($ :p "Here the same thing happens in software. When a needle stays outside
               its shaded zone for more than " (:dwell p) " s, its unit picks new
               random values for its row of " (m "w") ", every weight except its own
               spring. The dial flashes and the count goes up. Nothing else changes:
               the uniselector doesn’t know which way to go, only that the current
               wiring isn’t working."))

     ($ :section
        ($ :h2 "Ultrastability")
        ($ :p "So the homeostat has two loops. The fast one is the coupling: needles
               pushing on needles, many times a second. The slow one is the
               uniselectors: when the fast loop lets a needle stray too far, the slow
               loop changes the fast loop’s wiring. A wiring that can’t hold the
               needles is thrown away the moment it fails. A wiring that can is
               kept, simply because nothing ever pushes a needle out to trigger a
               change.")
        ($ :p "Ashby called this " ($ :em "ultrastability") ". The machine ends up
               adapted to whatever is acting on it without any picture of what a good
               wiring looks like, the way the units here keep rewiring until they
               find one that holds."
           ($ marginnote {:id "mn-less-sensitive"}
              "This is why a homeostat that has had some knocks seems to get calmer.
               It has kept the wirings that survived them."))
        ($ :p "You can see it best with a lasting change rather than a knock. On a
               phone, tilt it and hold the tilt. The tilt pushes the needles to one
               side, some leave their zones, and the units start clicking. Keep
               holding: after a while they find a wiring in which the push is
               balanced and every needle sits inside its zone again, off centre but
               steady."))

     ($ :section
        ($ :h2 "Seeing the wiring")
        ($ :p "Show wiring draws the twelve weights over the dials. Each curve is one
               unit pushing another, and the dot at its end marks the unit being
               pushed. A thick curve is a strong push. A warm curve means the
               pushed needle is moved the same way as the pusher; a cool one, the
               opposite way. When a unit rewires, the curves coming into it flash
               and change, and the others stay as they were, because a uniselector
               only changes its own unit’s inputs.")
        ($ :p "Settings lets you change the friction, the size of the safe zone and
               how hard a shake knocks the needles, pause the machine, and lock any
               unit’s uniselector so that its wiring can’t change."
           ($ sidenote {:id "sn-lock"}
              "Ashby ran experiments like this with his own machine, holding some
               units’ uniselectors fixed to see how the rest adapted around them."))
        ($ :p "Locking is a good way to see what the uniselectors are doing. Lock
               all four and the machine is merely stable or unstable, as wired.
               Lock three and the fourth has to find, on its own, inputs that make
               the whole system settle. Sometimes it can’t."))

     ($ :section
        ($ :h2 "Things to try")
        ($ :ul
           ($ :li "Tap one dial again and again. Watch whether the others follow it,
                   and whether the clicks come in bursts or not at all.")
           ($ :li "Press New wiring a few times. Some wirings are stable from the start
                   and never click; others take a dozen tries.")
           ($ :li "Once it is stable, knock it hard with a shake. Does the same wiring
                   recover, or does it have to search again?")
           ($ :li "Hold a steady tilt and count the clicks it takes to adapt. Then tilt
                   back to level and see whether the new wiring still works there.")))

     ($ :section
        ($ :h2 "Further reading")
        ($ :p "Ashby’s " ($ :em "An Introduction to Cybernetics") " is free online at "
           ($ :a {:href "https://pespmc1.vub.ac.be/ASHBBOOK.html"} "Principia Cybernetica")
           ", with the permission of his estate. "
           ($ :a {:href "https://dfornika.github.io/intro_to_cybernetics/"}
              "A companion to the book")
           " works through its early chapters with interactive examples."))))

(defui site []
  ($ :<>
     ($ page)
     ($ :footer.site-footer
        ($ :p "A small model of W. Ross Ashby’s homeostat. The same code runs as an
               Android app. Source on "
           ($ :a {:href "https://github.com/dfornika/ashby-homeostat-app"} "GitHub")
           "."))))

(defonce root
  (uix.dom/create-root (js/document.getElementById "app")))

(defn ^:export init []
  (uix.dom/render-root ($ site) root))
