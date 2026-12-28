(ns jmshelby.monopoly-web.scrolling
  "Where a screen opens: at its top after a link, and where the visitor was
  after going back or forward. The browser can't do the second one itself, as
  it tries before the screen is there.")

(defn position []
  js/window.scrollY)

(defn go-to! [position]
  (js/window.scrollTo 0 position))

(def ^:private storage-key "scroll-positions")

;; How far down the visitor was at each stop in the browser's history
(defonce ^:private positions
  (atom (try
          (js->clj (js/JSON.parse (.getItem js/sessionStorage storage-key)))
          (catch :default _ nil))))

;; The stop that's on screen. The browser can be further already.
(defonce ^:private shown (atom nil))

;; Where the screen opened, until its fonts are there or the visitor moves on
(defonce ^:private opened-at (atom nil))

(defn stop
  "The id of the stop in its history that the browser is at. A new one gets its
  id here."
  []
  (or (some-> js/history.state .-stop)
      (let [id (str (random-uuid))]
        (.replaceState js/history #js {:stop id} "")
        id)))

(defn leave!
  "Remembers how far down the visitor was at the stop they leave."
  [position]
  (swap! positions assoc @shown position))

(defn open!
  "Scrolls to where this stop should open. Its screen has just been put up."
  [stop]
  (reset! shown stop)
  (go-to! (reset! opened-at (get @positions stop 0)))
  ;; After loading the page, its fonts can come later and move the text
  (.then js/document.fonts.ready
         (fn []
           (when (= stop @shown)
             (when (some-> @opened-at pos?)
               (go-to! @opened-at))
             (reset! opened-at nil)))))

(defn- save!
  "Keeps the positions for when the page is loaded again."
  []
  (leave! (position))
  (try
    (.setItem js/sessionStorage storage-key (js/JSON.stringify (clj->js @positions)))
    (catch :default _)))

(defn start! []
  (set! js/history.scrollRestoration "manual")
  (doseq [event ["wheel" "touchstart" "pointerdown" "keydown" "click"]]
    (js/window.addEventListener event #(reset! opened-at nil) #js {:capture true :passive true}))
  (js/window.addEventListener "pagehide" save!)
  ;; The last that's heard from a page in the background if the browser ends it
  (js/document.addEventListener "visibilitychange" #(when (= "hidden" js/document.visibilityState) (save!))))
