(ns jmshelby.monopoly-web.views.parts
  "Pieces shared by the screens."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [reagent.dom :as rdom]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [counted number]]
   [jmshelby.monopoly-web.subs :as subs]))

(defn seat-color
  "The CSS color for a player's :color, or a neutral one without it. :you is
  the visitor's own player."
  [color]
  (case color
    nil  "var(--dim)"
    :you "var(--go)"
    (str "var(--p" color ")")))

(defn seat-dot [color]
  [:i.dot {:style {:background (seat-color color)}}])

(defn win-bars
  "A bar for each row from results/player-results. A line across them
  marks fair-rate, the percentage that would be an even share, unless that's 0."
  [rows fair-rate]
  [:ul.wins
   (for [{:keys [player rate]} rows
         :let [{:keys [id name color strategy]} player]]
     ^{:key id}
     [:li.win
      [:span name [:small (results/strategy-label strategy)]]
      [:div
       [:i {:style {:width (str rate "%") :background (seat-color color)}}]
       (when (pos? fair-rate)
         [:em {:style {:left (str fair-rate "%")}}])]
      [:b (results/whole-percent rate "<" ">")]])])

(defn section
  "A titled section that starts closed and opens when pressed."
  [title body]
  [:details [:summary title] body])

(defn facts
  "Rows of [label value], such as those of results/report."
  [rows]
  [:dl
   (for [[index [label value]] (map-indexed vector rows)]
     ^{:key index} [:div [:dt label] [:dd value]])])

(defn report
  "The sections of results/report."
  [sections]
  [:<>
   (for [{:keys [title note rows]} sections]
     ^{:key title}
     [section title [:<>
                     (when note
                       [:p.dim.sm note])
                     [facts rows]]])])

(defn running-mark
  "A dot for the navigation, if this item's screen has a run going."
  [item]
  (when (= item @(re-frame/subscribe [::subs/running]))
    [:i.running [:span.unseen ", running"]]))

(defn change-and-focus!
  "For a button that can go away when it's pressed: moves the keyboard to the
  first of the elements that's there afterwards."
  [event & element-ids]
  (re-frame/dispatch event)
  (re-frame/dispatch (into [::events/focus] element-ids)))

(defn button
  "A button that changes the screen, and then moves the keyboard to another
  element."
  [attributes event focus label]
  [:button (assoc attributes
                  :type     "button"
                  :on-click #(change-and-focus! event focus))
   label])

(defn stop-button
  "If the run ends by itself while the keyboard is here, the title gets it, as
  this button goes away."
  [title-id]
  (r/create-class
   {:display-name "stop-button"
    :component-will-unmount
    (fn [this]
      (when (= js/document.activeElement (rdom/dom-node this))
        (some-> (js/document.getElementById title-id)
                (.focus #js {:preventScroll true}))))
    :reagent-render
    (fn [title-id]
      [button {} [::events/stop-run] title-id "Stop"])}))

(defn pace
  "How long the games took and how fast they went, while they run and after."
  [{:keys [status results elapsed-ms]}]
  (let [games (count results)
        pace  (results/pace games elapsed-ms)]
    (if (= :running status)
      [:p.pace.dim.sm (str (number games) " done" (when (pos? games) (str " · " pace)))]
      (when (pos? games)
        [:p.pace.dim.sm (str (counted games "game") " in " pace)]))))

(defn progress
  "How far a run is. pace goes under it."
  [done total]
  [:div.bar {:role           "progressbar"
             :aria-label     "Games done"
             :aria-valuemin  0
             :aria-valuemax  total
             :aria-valuenow  done}
   [:i {:style {:width (str (/ (* 100 done) total) "%")}}]])

(defn modified?
  "True for a click or key press with another key held down. Those are for the
  browser, such as opening a link in a new tab, or going back."
  [event]
  (or (.-altKey event) (.-ctrlKey event) (.-metaKey event) (.-shiftKey event)))

(defn- tab-for-key
  "Which tab a key press moves to, by position, or nil if it isn't for the
  tabs."
  [event position total]
  (when-not (modified? event)
    (case (.-key event)
      "ArrowRight" (mod (inc position) total)
      "ArrowLeft"  (mod (dec position) total)
      "Home"       0
      "End"        (dec total)
      nil)))

(defn- panel-id [id tab]
  (str id "-" (name tab)))

(defn- tab-id [id tab]
  (str (panel-id id tab) "-tab"))

(defn tab-panel
  "The attributes of the element that a tab shows. id is the one given to tabs."
  [id tab]
  {:role "tabpanel" :id (panel-id id tab) :aria-labelledby (tab-id id tab)})

(defn tabs
  "items are [key label]. An :id ties the tabs to their panels, which get their
  attributes from tab-panel. A :class is for how the row looks."
  [{:keys [selected on-select items id class]}]
  (let [ids  (mapv first items)
        move (fn [event]
               (when-let [position (tab-for-key event (.indexOf ids selected) (count ids))]
                 (.preventDefault event)
                 (on-select (ids position))
                 (.focus (aget (.. event -currentTarget -children) position))))]
    [:div.tabs {:class class :role "tablist" :on-key-down move}
     (for [[tab label] items
           :let [selected? (= tab selected)]]
       ^{:key tab}
       [:button {:type          "button"
                 :role          "tab"
                 :id            (when id (tab-id id tab))
                 :aria-selected selected?
                 ;; The other panels may not be on the page
                 :aria-controls (when (and id selected?) (panel-id id tab))
                 :tab-index     (if selected? 0 -1)
                 :on-click      #(on-select tab)}
        label])]))
