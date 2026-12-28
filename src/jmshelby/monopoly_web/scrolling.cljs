(ns jmshelby.monopoly-web.scrolling
  "Where a screen opens: at its top after a link, and where the visitor was
  after going back or forward. The browser can't do the second one itself. On
  phones it's main that scrolls, not the page, and it tries before the screen
  is there.")

(defn- main []
  (js/document.querySelector "main"))

(defn- scroller
  "What scrolls: main between the fixed bars of a phone, otherwise the page."
  []
  (if (= "auto" (.-overflowY (js/getComputedStyle (main))))
    (main)
    js/document.scrollingElement))

(defn position []
  (.-scrollTop (scroller)))

(defn go-to! [position]
  (set! (.-scrollTop (scroller)) position))

;; ======= Going back and forward ==============

(def ^:private storage-key "scroll-positions")

;; How far down the visitor was at each stop in the browser's history
(defonce ^:private positions
  (atom (try
          (js->clj (js/JSON.parse (.getItem js/sessionStorage storage-key)))
          (catch :default _ nil))))

;; The stop that's on screen
(defonce ^:private current-stop (atom nil))

(defn- stop-id
  "The id of this stop in the browser's history. A new one gets its id here."
  []
  (or (some-> js/history.state .-stop)
      (let [id (str (random-uuid))]
        (.replaceState js/history #js {:stop id} "")
        id)))

(defn leave!
  "Remembers how far down the visitor was on the screen they leave."
  [position]
  (swap! positions assoc @current-stop position))

(defn open!
  "Scrolls to where the screen that was just put up should open."
  []
  (go-to! (get @positions (reset! current-stop (stop-id)) 0)))

(defn- leave-page! []
  (leave! (position))
  ;; For when the page is loaded again
  (try
    (.setItem js/sessionStorage storage-key (js/JSON.stringify (clj->js @positions)))
    (catch :default _)))

;; ======= Keys ================================

(def ^:private scrolling-keys
  #{" " "PageDown" "PageUp" "End" "Home" "ArrowDown" "ArrowUp"})

(defn- focus-main!
  "Keys only scroll main once the keyboard's focus is in it."
  [event]
  (when (and (scrolling-keys (.-key event))
             (= (main) (scroller))
             (not (.contains (main) js/document.activeElement)))
    (.focus (main) #js {:preventScroll true})))

(defn start! []
  (set! js/history.scrollRestoration "manual")
  (js/window.addEventListener "pagehide" leave-page!)
  (js/window.addEventListener "keydown" focus-main!))
