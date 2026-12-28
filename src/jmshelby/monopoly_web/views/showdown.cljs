(ns jmshelby.monopoly-web.views.showdown
  "Showdown: many games between the same players, and who won them."
  (:require
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.device :as device]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [number]]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.views.parts :as parts]
   [jmshelby.monopoly-web.views.setup :as setup]))

(defn- title
  "Takes the keyboard along when one part of the screen replaces another, and
  tells screen readers how a run ended."
  [text]
  [:h1#showdown-title {:tab-index -1 :aria-live "polite"} text])

(defn- button
  "A button that changes what the screen shows."
  [attributes event label]
  [parts/button attributes event "showdown-title" label])

;; ======= Setup ===============================

(defn- how-many-games [chosen]
  [:div.how-many {:role "group" :aria-labelledby "how-many"}
   [:h2#how-many "How many games?"]
   [:div.chips
    (for [games (device/games-to-pick (device/touch?))]
      ^{:key games}
      [:button {:type         "button"
                :aria-pressed (= games chosen)
                :on-click     #(re-frame/dispatch [::events/set-games games])}
       (number games)])]])

(defn- setup-screen [{:keys [games results]}]
  (let [can-run? @(re-frame/subscribe [::subs/can-run?])]
    [:div.wrap.col
     [:div.row.top
      [title "Set up a showdown"]
      (when (seq results)
        [button {:class "quiet"} [::events/back-to-results] "Back to the results"])]
     [:p.dim "These computer players meet again and again. Change their names if you like, and pick a strategy for each: how it buys, builds and trades. Seats and first turn are random every game, so nobody gets a lasting edge."]
     [how-many-games games]
     [setup/player-cards {}]
     [:div.act
      [button {:class            "go"
               :disabled         (not can-run?)
               :aria-describedby (when-not can-run? "names-to-fix")}
       [::events/start-showdown]
       (str "Run " (number games) " games")]
      [setup/names-to-fix]]]))

;; ======= Results =============================

(defn- room-for
  "Invisible texts, which make the element they're in as high as the highest."
  [possible-texts players total]
  [:<>
   (for [text (possible-texts players total)]
     ^{:key text} [:i {:data-text text}])])

(defn- steady
  "Text that changes while games run, with room for whatever it can say. So
  what's below it stays put."
  [element possible-texts players total text]
  [element
   [room-for possible-texts players total]
   [:span text]])

(defn- games-won-by
  "Results with only a winner, nil for none."
  [& ids]
  (map #(hash-map :winner %) ids))

(defn- so-far [text]
  (str text " so far"))

(defn- possible-headlines [players total]
  (let [ids (map :id players)]
    (map so-far
         (concat ["No clear leader" (results/headline players (games-won-by nil))]
                 (for [id ids]
                   (results/headline players (games-won-by id)))
                 ;; Almost all games, which takes more than 100
                 (when (< 100 total)
                   (for [id ids]
                     (results/headline players (apply games-won-by nil (repeat 200 id)))))
                 (for [[a & others] (take-while next (iterate rest ids))
                       b            others]
                   (results/headline players (games-won-by a b)))))))

(defn- headline-so-far [players results rows]
  (let [{most-wins :wins best-rate :rate} (first rows)
        leaders (count (take-while #(= most-wins (:wins %)) rows))]
    (so-far (if (and (pos? most-wins)
                     (or (< 2 leaders) (< best-rate 1)))
              "No clear leader"
              (results/headline players results)))))

(defn- possible-no-winner-texts [_ total]
  (let [too-long {:hit-failsafe true}
        others   (repeat (- total 2) too-long)]
    (cons "Every game so far had a winner."
          (map results/without-winner
               [(list* too-long too-long others)
                (list* {:winner "a"} too-long others)
                (list* {:winner "a"} {:had-exception true} others)]))))

(defn- possible-line-texts [players _]
  (map #(results/what-the-line-means players %)
       [(games-won-by "a") (games-won-by "a" nil)]))

(defn- win-rates [{:keys [status players results total]}]
  (let [rows      (results/player-results players results)
        running?  (= :running status)
        no-winner (results/without-winner results)
        line      (results/what-the-line-means players results)]
    [:div.panel
     (when running?
       [steady :h2.steady possible-headlines players total (headline-so-far players results rows)])
     [parts/win-bars
      ;; In one place while they change
      (if running?
        (sort-by #(.indexOf players (:player %)) rows)
        rows)
      (results/even-share players results)]
     (if running?
       [:<>
        [steady :p.steady.dim.sm possible-no-winner-texts players total
         (or no-winner "Every game so far had a winner.")]
        [steady :p.steady.dim.sm possible-line-texts players total line]]
       [:<>
        (when no-winner [:p.dim.sm no-winner])
        (when (seq line) [:p.dim.sm line])])]))

(defn- key-numbers
  [{:keys [total-games games-with-winner typical-turns total-auctions-initiated]}]
  (let [games    (number total-games)
        auctions (number (/ total-auctions-initiated total-games) 1)]
    [:div.figs
     (for [[value label] [[games (if (= "1" games) "game played" "games played")]
                          [(number games-with-winner) "had a winner"]
                          [(number typical-turns) "turns in a typical game"]
                          [auctions (if (= "1" auctions) "auction per game" "auctions per game")]]]
       ^{:key label}
       [:div.panel [:b value] [:span.dim.sm label]])]))

(defn- run-screen [{:keys [status players results stats total message reload?] :as showdown}]
  (let [running? (= :running status)]
    [:div.wrap.col.results {:class (when running? "changing")}
     [:div.row.top
      [title (cond
               running?         (str "Running " (number total) " games")
               (empty? results) "No games were finished"
               :else            (results/headline players results))]
      (when-not running?
        [:<>
         (if reload?
           [button {} [::events/reload-page] "Reload the page"]
           [button {} [::events/repeat-showdown] "Run it again"])
         [button {:class "quiet"} [::events/change-players] "Change players"]])]
     (when running?
       [parts/progress (count results) total])
     [parts/pace showdown]
     (when running?
       [:div.row
        [parts/stop-button "showdown-title"]])
     (when message
       [:p {:class (if (= :failed status) "warn" "dim"), :role "status"} message])
     (when (seq results)
       [:<>
        [win-rates showdown]
        [key-numbers stats]
        [parts/report @(re-frame/subscribe [::subs/showdown-report])]
        (when-not running?
          [:div.panel.row
           [:p (str "Curious how a game between these " (results/number-word (count players)) " plays out?")]
           [:button {:type "button" :on-click #(re-frame/dispatch [::events/watch-showdown-players])}
            "Watch one game"]])])]))

(defn showdown []
  (let [{:keys [setting-up?] :as showdown} @(re-frame/subscribe [::subs/showdown])]
    (if setting-up?
      [setup-screen showdown]
      [run-screen showdown])))

(defmethod routes/panels :showdown [_] [showdown])
