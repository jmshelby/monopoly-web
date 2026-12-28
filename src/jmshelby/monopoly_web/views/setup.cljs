(ns jmshelby.monopoly-web.views.setup
  "The cards for choosing who plays, shared by Showdown and Watch."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.labels :refer [how-tough join-names]]
   [jmshelby.monopoly-web.strategies :as strategies]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.table :as table]
   [jmshelby.monopoly-web.views.parts :as parts]))

(defn- typed-value [event]
  (.. event -target -value))

(defn text-box
  "An input that shows exactly what's typed until it's left or Enter is
  pressed, though what's kept can be different: \"Leo\" for \"Leo \", or a
  number within its limits."
  [_]
  (let [typed (r/atom nil)]
    (fn [{:keys [value on-type on-leave] :as attributes}]
      (let [leave! (fn []
                     (reset! typed nil)
                     (when on-leave
                       (on-leave)))]
        [:input (-> attributes
                    (dissoc :on-type :on-leave)
                    (assoc :value       (or @typed value)
                           :on-change   #(on-type (reset! typed (typed-value %)))
                           :on-blur     (fn [_] (leave!))
                           :on-key-down (fn [^js event]
                                          (when (and (= "Enter" (.-key event))
                                                     ;; Not when it chooses a word, in Japanese for example
                                                     (not (.. event -nativeEvent -isComposing)))
                                            (leave!)))))]))))

;; ======= Settings ============================

(defn setting-control
  "What changes one of the settings of a player's strategy."
  [{:keys [id settings]} {:keys [key label kind options] :as setting}]
  (let [value   (get settings key)
        change! #(re-frame/dispatch [::events/table-set-setting id key %])]
    (case kind
      :number [:label.setting
               [:span label]
               [text-box (merge (select-keys setting [:min :max :step])
                                {:type    "number"
                                 :value   value
                                 :on-type #(let [number (js/parseFloat %)]
                                             (when-not (js/isNaN number)
                                               (change! number)))})]]
      :choice [:label.setting
               [:span label]
               ;; By position, as a value can be anything
               [:select {:value     (.indexOf (mapv first options) value)
                         :on-change #(change! (first (nth options (js/parseInt (typed-value %)))))}
                (for [[position [_ label]] (map-indexed vector options)]
                  ^{:key position} [:option {:value position} label])]]
      :toggle [:button.sw {:type         "button"
                           :role         "switch"
                           :aria-checked (boolean value)
                           :on-click     #(change! (not value))}
               label
               [:i]])))

;; ======= Cards ===============================

(def ^:private places ["Goes first" "Second" "Third" "Fourth" "Fifth" "Sixth"])

(defn- element-id [part player]
  (str part "-" (:id player)))

(defn- change-and-focus!
  "For a button that can go away when it's pressed: moves the keyboard to the
  first of the elements that's there afterwards."
  [event & element-ids]
  (re-frame/dispatch event)
  (re-frame/dispatch (into [::events/focus] element-ids)))

(defn- move-buttons [{:keys [id name] :as player} first? last?]
  (let [button (fn [part delta label arrow disabled? other-part]
                 [:button {:type       "button"
                           :id         (element-id part player)
                           :disabled   disabled?
                           :aria-label label
                           :on-click   #(change-and-focus! [::events/table-move id delta]
                                                           (element-id part player)
                                                           (element-id other-part player))}
                  arrow])]
    [:span.ord
     (button "earlier" -1 (str "Move " name " earlier") "↑" first? "later")
     (button "later" 1 (str "Move " name " later") "↓" last? "earlier")]))

(defn- player-card
  [{:keys [player position table name-draft name-error ordered?]}]
  (let [{:keys [id name color strategy]} player
        {:keys [difficulty description settings]} (strategies/entry strategy)
        neighbors  (concat (drop (inc position) table) (reverse (take position table)))]
    [:li.seat
     [parts/seat-dot color]
     [text-box {:class            "nm"
                :type             "text"
                :value            (or name-draft name)
                :on-type          #(re-frame/dispatch [::events/type-name id %])
                :on-leave         #(re-frame/dispatch [::events/use-names])
                :auto-complete    "off"
                :spell-check      false
                :aria-label       (str "Name of player " (inc position))
                :aria-invalid     (some? name-error)
                :aria-describedby (when name-error (element-id "name-error" player))}]
     [:select {:value      (clojure.core/name strategy)
               :aria-label (str "How " name " plays")
               :on-change  #(re-frame/dispatch [::events/table-set-strategy id (keyword (typed-value %))])}
      (for [{:keys [id label]} (strategies/entries)]
        ^{:key id} [:option {:value (clojure.core/name id)} label])]
     (when (> (count table) table/min-players)
       [:button.x {:type       "button"
                   :id         (element-id "remove" player)
                   :aria-label (str "Remove " name)
                   :on-click   #(apply change-and-focus! [::events/table-remove-player id]
                                       (concat (map (partial element-id "remove") neighbors)
                                               ["add-player"]))}
        "✕"])
     [:div.about
      (when name-error
        [:p.sm.warn {:id (element-id "name-error" player), :role "alert"} name-error])
      [:p.dim.sm (str (how-tough difficulty) ". " description)]]
     (for [setting settings]
       ^{:key (:key setting)} [setting-control player setting])
     (when ordered?
       [:<>
        [:span.pos (places position)]
        [move-buttons player (zero? position) (= (inc position) (count table))]])]))

(defn player-cards
  "A card for each player at the table, and buttons to change them all. With
  :ordered?, the cards are in one column that shows the playing order, with
  arrows to change it."
  [{:keys [ordered?]}]
  (let [table  @(re-frame/subscribe [::subs/table])
        drafts @(re-frame/subscribe [::subs/name-drafts])
        errors @(re-frame/subscribe [::subs/name-errors])]
    [:<>
     [:ul.seats {:class (when ordered? "line")}
      (for [[position {:keys [id] :as player}] (map-indexed vector table)]
        ^{:key id}
        [player-card {:player     player
                      :position   position
                      :table      table
                      :name-draft (drafts id)
                      :name-error (errors id)
                      :ordered?   ordered?}])]
     [:div.row
      ;; Never goes away or loses the keyboard, or one press too many would
      ;; shuffle all strategies
      [:button.quiet {:type          "button"
                      :id            "add-player"
                      :aria-disabled (= table/max-players (count table))
                      :on-click      #(re-frame/dispatch [::events/table-add-player])}
       "Add a player"]
      [:button.quiet {:type     "button"
                      :on-click #(re-frame/dispatch [::events/table-shuffle-strategies])}
       "Shuffle strategies"]]]))

(defn names-to-fix
  "Why the players can't start yet, for beside the button that starts them.
  It's described by #names-to-fix."
  []
  (let [errors    @(re-frame/subscribe [::subs/name-errors])
        positions (keep-indexed (fn [index {:keys [id]}]
                                  (when (errors id)
                                    (inc index)))
                                @(re-frame/subscribe [::subs/table]))]
    (when (seq positions)
      [:p#names-to-fix.sm.warn
       (if (next positions)
         (str "Players " (join-names positions) " need other names first.")
         (str "Player " (first positions) " needs another name first."))])))
