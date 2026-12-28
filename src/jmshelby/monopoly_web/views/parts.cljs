(ns jmshelby.monopoly-web.views.parts
  "Pieces shared by the screens."
  (:require
   [jmshelby.monopoly-web.game.results :as results]))

(defn seat-color
  "The CSS color for a player's :color."
  [color]
  (str "var(--p" color ")"))

(defn seat-dot [color]
  [:i.dot {:style {:background (seat-color color)}}])

(defn- short-percent [rate]
  (cond
    (< 0 rate 1)    "<1%"
    (< 99 rate 100) ">99%"
    :else           (str (js/Math.round rate) "%")))

(defn win-bars
  "A bar for each row from results/player-results. A line across them
  marks fair-rate, the percentage that would be an even share."
  [rows fair-rate]
  [:ul.wins
   (for [{:keys [player rate]} rows
         :let [{:keys [id name color strategy]} player]]
     ^{:key id}
     [:li.win
      [:span name [:small (results/strategy-label strategy)]]
      [:div
       [:i {:style {:width (str rate "%") :background (seat-color color)}}]
       [:em {:style {:left (str fair-rate "%")}}]]
      [:b (short-percent rate)]])])

(defn section
  "A titled section that starts closed and opens when pressed."
  [title body]
  [:details [:summary title] body])

(defn- tab-for-key
  "Which tab a key press moves to, by position, or nil if it isn't for the
  tabs. With another key held down it's for the browser, such as going back."
  [event position total]
  (when-not (or (.-altKey event) (.-ctrlKey event) (.-metaKey event))
    (case (.-key event)
      "ArrowRight" (mod (inc position) total)
      "ArrowLeft"  (mod (dec position) total)
      "Home"       0
      "End"        (dec total)
      nil)))

(defn tabs [{:keys [selected on-select items]}]
  (let [ids  (mapv first items)
        move (fn [event]
               (when-let [position (tab-for-key event (.indexOf ids selected) (count ids))]
                 (.preventDefault event)
                 (on-select (ids position))
                 (.focus (aget (.. event -currentTarget -children) position))))]
    [:div.tabs {:role "tablist" :on-key-down move}
     (for [[id label] items
           :let [selected? (= id selected)]]
       ^{:key id}
       [:button {:type          "button"
                 :role          "tab"
                 :aria-selected selected?
                 :tab-index     (if selected? 0 -1)
                 :on-click      #(on-select id)}
        label])]))
