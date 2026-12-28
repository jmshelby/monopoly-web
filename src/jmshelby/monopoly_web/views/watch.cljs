(ns jmshelby.monopoly-web.views.watch
  "Watch: one game, played turn by turn on a board. Until its last turn,
  nothing here may tell how the game ends, or when."
  (:require
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [reagent.dom :as rdom]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.game.recording :as recording]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [join-names money]]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.views.board :as board]
   [jmshelby.monopoly-web.views.chart :as chart]
   [jmshelby.monopoly-web.views.parts :as parts :refer [button]]
   [jmshelby.monopoly-web.views.setup :as setup]))

(defn- change-players []
  [button {:class "quiet"} [::events/change-watched-players] "watch-title" "Change players"])

;; ======= What there is to tell ===============

(defn- ending
  "How the game ended, in a sentence."
  [{:keys [players frames outcome]}]
  (let [{:keys [status winner message]} outcome]
    (case status
      :won   (let [seat (.indexOf (mapv :id players) winner)]
               (str (:name (nth players seat)) " wins with a net worth of "
                    (money (nth (:worth (peek frames)) seat)) "!"))
      :limit "Nobody won. The game went on too long, so it was stopped."
      :error (cond
               (= recording/everyone-bankrupt message) "Everyone went bankrupt, so nobody wins."
               (str/blank? message)                    "This game stopped because of an error."
               :else (str "This game stopped because of an error: " message)))))

(defn- happening
  "The most important thing in a turn."
  [{:keys [log frames]} frame]
  (:text (nth log (:headline (nth frames frame)))))

;; ======= The board ===========================

(defn- pressed-square
  "The square under a click on the board, or nil in the middle."
  [event]
  (let [box   (.getBoundingClientRect (.-currentTarget event))
        place (fn [position start size] (* 700 (/ (- position start) size)))]
    (board/square-at (place (.-clientX event) (.-left box) (.-width box))
                     (place (.-clientY event) (.-top box) (.-height box)))))

(defn- square-for-key
  "Which square a key press goes to from this one, or nil without one. The
  board goes clockwise."
  [key square]
  (case key
    "ArrowRight" (if square (mod (inc square) 40) 0)
    "ArrowLeft"  (if square (mod (dec square) 40) 39)
    "Escape"     nil
    square))

(defn- percent [length]
  (str (/ length 7) "%"))

(defn- card-place
  "Beside a square, towards the middle. Moved back by the same share of the
  card's own size, it never sticks out of the board."
  [square]
  (let [[x y w h] (board/square-box square)
        across    (percent (+ x (/ w 2)))
        down      (percent (+ y (/ h 2)))]
    (case (quot square 10)
      0 {:bottom "13%" :left across :transform (str "translateX(-" across ")")}
      1 {:left "13%" :top down :transform (str "translateY(-" down ")")}
      2 {:top "13%" :left across :transform (str "translateX(-" across ")")}
      3 {:right "13%" :top down :transform (str "translateY(-" down ")")})))

(defn- square-card
  "Which square this is, who owns it and what's on it."
  [square options]
  (let [[x y w h]             (board/square-box square)
        {:keys [label facts]} (board/about square options)]
    [:<>
     [:i.picked {:style {:left (percent x) :top (percent y) :width (percent w) :height (percent h)}}]
     [:div.card {:style (card-place square)}
      [:b label]
      (for [fact facts]
        ^{:key fact} [:span fact])]]))

(defn- pressable-board
  "The board with what's said in the middle of it. Pressing a square tells
  more about it, as do the arrow keys."
  [_ & _]
  (let [picked (r/atom nil)
        pick!  (fn [square] (swap! picked #(when (not= square %) square)))]
    (fn [options & middle]
      [:div.on-board {:tab-index   0
                      :role        "group"
                      :aria-label  "Board. The left and right arrow keys look at one square at a time."
                      :on-click    #(pick! (pressed-square %))
                      :on-key-down #(when-not (parts/modified? %)
                                      (swap! picked (partial square-for-key (.-key %))))}
       [board/board options]
       (into [:<>] middle)
       ;; Already there before the first card, or screen readers could miss that
       [:div {:role "status"}
        (when-let [square @picked]
          [square-card square options])]])))

(defn- game-board [{:keys [players data frame playing? fast? heat?]} now said last?]
  [pressable-board
   {:players players
    :frame   now
    :turn    (inc frame)
    ;; At fast speed there's no time for it
    :route   (when (and playing? (not fast?)) (recording/route data frame))
    :heat    (when heat? (recording/landings (:moves data) (:tx now)))}
   ;; The board's description and the text for screen readers say these too
   [:p.turn {:aria-hidden true}
    "Turn " (inc frame)
    (let [{:keys [name color]} (nth players (:player now))]
      [:small [parts/seat-dot color] name])]
   [:p.say {:aria-hidden true
            :class       [(when heat? "short") (when (< 80 (count said)) "long") (when last? "end")]}
    said]])

(defn- waiting-board
  "What's there while the game is being played for the first time."
  []
  [:div.on-board.waiting
   [board/board {}]
   [:p.turn "Playing the game"]
   [:div.say
    [:p "The whole game is played first, so you can jump to any turn. A long one can take a few seconds."]
    [:div.bar [:i]]]])

;; ======= Controls ============================

(defn- main-button
  "Always the same button, so the keyboard stays on it when it changes."
  [{:keys [status playing?]} last?]
  (let [[event label] (cond
                        (= :loading status) [[::events/change-watched-players] "Stop"]
                        playing?            [[::events/toggle-play] "Pause"]
                        last?               [[::events/replay] "Replay"]
                        :else               [[::events/toggle-play] "Play"])]
    [button {:id "watch-play" :class (when-not (= :loading status) "go")}
     event
     (if (= :loading status) "watch-title" "watch-play")
     label]))

(defn- controls [{:keys [status frame fast? heat?] :as watch} last-frame]
  (let [ready? (= :ready status)
        last?  (and ready? (= frame last-frame))]
    [:<>
     [:input {:type           "range"
              :min            0
              :max            (if ready? last-frame 1)
              :value          frame
              :disabled       (not ready?)
              :aria-label     "Turn"
              :aria-valuetext (str "Turn " (inc frame))
              :on-change      #(re-frame/dispatch [::events/seek (js/parseInt (.. % -target -value))])}]
     [:div.row.controls
      [main-button watch last?]
      (cond
        last?  [:<>
                [button {} [::events/watch-another-game] "watch-title" "New game, same players"]
                [change-players]]
        ready? [:<>
                [:button {:type "button" :on-click #(re-frame/dispatch [::events/toggle-speed])}
                 (if fast? "Fast speed" "Normal speed")]
                [button {:class "quiet"} [::events/seek last-frame] "watch-play" "Skip to the end"]])
      (when ready?
        [:button.sw {:type         "button"
                     :role         "switch"
                     :aria-checked heat?
                     :on-click     #(re-frame/dispatch [::events/toggle-heat-map])}
         "Heat map"
         [:i]])]]))

;; ======= Net worth ===========================

(defn- standings
  "The players, richest first. now is the frame that's showing, if there is one."
  [players now]
  (let [rows    (map-indexed (fn [seat player]
                               {:player player
                                :worth  (get-in now [:worth seat])
                                :out?   (contains? (:out now) seat)})
                             players)
        richest (reduce max 1 (:worth now))]
    [:ul.standings
     (for [{:keys [worth out?] {:keys [id name color strategy]} :player}
           (sort-by (juxt :out? (comp - :worth)) rows)]
       ^{:key id}
       [:li.stand {:class (when out? "out")}
        [parts/seat-dot color]
        [:span name [:small (results/strategy-label strategy)]]
        [:i {:style {:width (str (/ (* 100 worth) richest) "%") :background (parts/seat-color color)}}]
        [:span (cond
                 out?  "Out"
                 worth (money worth))]])]))

;; ======= Big moments and the full log ========

(def ^:private chunk-size 50)

(defn- log-chunk
  "The entries from start up to end, latest first. In chunks, a new entry
  redraws only the one it's in, and not the whole log of a long game, and the
  browser can skip those that are out of sight. now is the frame that's
  showing, if one of these belongs to it."
  [entries start end now]
  [:ul
   (for [index (range (dec end) (dec start) -1)
         :let  [{:keys [frame text]} (nth entries index)]]
     ^{:key index}
     [:li
      [:button {:type      "button"
                :tab-index -1
                :class     (when (= now frame) "now")
                :on-click  #(re-frame/dispatch [::events/seek frame])}
       [:span (inc frame)]
       [:span text]]])])

(defn- entry-list [entries log-frame now]
  (let [total (recording/entries-by entries log-frame)]
    [:<>
     (for [start (reverse (range 0 total chunk-size))
           :let  [end (min total (+ start chunk-size))]]
       ^{:key start}
       [log-chunk entries start end (when (= now (:frame (nth entries (dec end)))) now)])]))

(defn- move-in-log!
  "Moves the keyboard along the entries, as they would be too many stops."
  [event]
  (when-let [direction ({"ArrowDown" 1 "ArrowUp" -1} (when-not (parts/modified? event) (.-key event)))]
    (let [entries (array-seq (.querySelectorAll (.-currentTarget event) "li button"))
          current (.indexOf entries js/document.activeElement)
          next    (nth entries (max 0 (+ current direction)) nil)]
      (.preventDefault event)
      (when next
        (re-frame/dispatch [::events/read-log true])
        (.focus next)))))

(def ^:private tabs-id "watched")

(defn- panel [tab attributes & content]
  (into [:div.list (merge (parts/tab-panel tabs-id tab) {:tab-index 0} attributes)] content))

(defn- log-panel
  "Follows the game, until someone scrolls down to read. Then it stays as it
  is, so nothing moves away under their eyes."
  [_]
  (r/create-class
   {:display-name "log-panel"
    :component-did-update
    (fn [this [_ before]]
      (when (and (:log-frame before) (not (:log-frame (r/props this))))
        (set! (.-scrollTop (rdom/dom-node this)) 0)))
    :reagent-render
    (fn [{:keys [tab entries frame log-frame]}]
      [panel tab
       {:on-key-down move-in-log!
        :on-scroll   (fn [event]
                       (let [reading? (pos? (.. event -currentTarget -scrollTop))]
                         (when (not= reading? (some? log-frame))
                           (re-frame/dispatch [::events/read-log reading?]))))}
       (if (zero? (recording/entries-by entries (or log-frame frame)))
         [:p.dim.sm "Big moments show up here as the game plays."]
         [entry-list entries (or log-frame frame) frame])])}))

(defn- numbers-panel [numbers last?]
  (if last?
    [panel :numbers {:class "numbers"}
     (for [{:keys [title rows]} numbers]
       ^{:key title} [:section [:h3 title] [parts/facts rows]])]
    [panel :numbers {}
     [:p.dim.sm "The numbers fill in when the game ends."]]))

(defn- details [{:keys [data frame tab log-frame]} moments last?]
  [:div.details
   [parts/tabs {:id        tabs-id
                :selected  tab
                :on-select #(re-frame/dispatch [::events/set-watch-tab %])
                :items     [[:moments "Big moments"] [:log "Full log"] [:numbers "Numbers"]]}]
   (if (= :numbers tab)
     [numbers-panel (:numbers data) last?]
     ^{:key tab}
     [log-panel {:tab tab :entries (if (= :log tab) (:log data) moments) :frame frame :log-frame log-frame}])
   (when (and log-frame (< log-frame frame))
     [button {:class "latest"} [::events/read-log false] (:id (parts/tab-panel tabs-id tab)) "Back to the latest"])])

;; ======= Screens =============================

(defn- game-screen [{:keys [players data frame playing?] :as watch}]
  (let [now        (when data (recording/board-at data frame))
        last-frame (dec (count (:frames data)))
        last?      (= frame last-frame)
        said       (when data (if last? (ending data) (happening data frame)))]
    [:div.game
     [:div.table
      (if data
        [game-board watch now said last?]
        [waiting-board])
      [controls watch last-frame]
      ;; Every turn, unless it's playing. That would be too much to listen to.
      [:p.unseen {:role "status"}
       (when (and data (not playing?))
         (str "Turn " (inc frame) ", " (:name (nth players (:player now))) ". " said))]]
     [:div.col
      [:div.panel
       [:h2 "Net worth"]
       [standings players now]
       (when data
         [chart/net-worth {:frames (:frames data) :players players :frame frame}])]
      (when data
        [details watch @(re-frame/subscribe [::subs/big-moments]) last?])
      ;; At the end it's with the other choices
      (when (and data (not last?))
        [:div.row [change-players]])]]))

(defn- setup-screen []
  (let [can-run? @(re-frame/subscribe [::subs/can-run?])]
    [:<>
     [:p.dim "The top player goes first. Use the arrows to change the order."]
     [setup/player-cards {:ordered? true}]
     [:div.act
      [button {:class            "go"
               :disabled         (not can-run?)
               :aria-describedby (when-not can-run? "names-to-fix")}
       [::events/watch-game] "watch-title" "Watch the game"]
      [setup/names-to-fix]]]))

(defn- failed-screen [{:keys [message reload?]}]
  [:<>
   [:p.warn {:role "status"} message]
   [:div.row
    (if reload?
      [button {:class "go"} [::events/reload-page] "watch-title" "Reload the page"]
      [button {:class "go"} [::events/watch-another-game] "watch-title" "Try again"])
    [change-players]]])

(defn- guarded
  "The screen. Its rows of buttons ignore presses for half a second after they
  change. Then the second press of two, or one just as the game ends, can't hit
  a button that wasn't there yet, and lose the game. buttons is any value that
  changes along with them."
  [_ & _]
  (let [changed   (atom ##-Inf)
        too-soon? (fn [^js event]
                    (and (< (- (js/performance.now) @changed) 500)
                         (.. event -target (closest ".row, .act"))))]
    (r/create-class
     {:display-name "guarded"
      :component-did-update
      (fn [this [_ before]]
        (when (not= before (second (r/argv this)))
          (reset! changed (js/performance.now))))
      :reagent-render
      (fn [_ & content]
        (into [:div.wrap.col {:on-click-capture #(when (too-soon? %) (.stopPropagation %))}]
              content))})))

(defn watch []
  (let [{:keys [status players data frame] :as watch} @(re-frame/subscribe [::subs/watch])]
    [guarded [status (= (inc frame) (count (:frames data)))]
     ;; One element for all of them, so the keyboard can stay on it
     [:h1#watch-title {:tab-index -1
                       :aria-live "polite"
                       :class     (when (#{:loading :ready} status) "unseen")}
      (case status
        :idle    "Who’s at the table?"
        :loading "Playing the game"
        :ready   (str "A game between " (join-names (map :name players)))
        :failed  "There’s no game to watch")]
     (case status
       :idle   [setup-screen]
       :failed [failed-screen watch]
       [game-screen watch])]))

(defmethod routes/panels :watch [_] [watch])
