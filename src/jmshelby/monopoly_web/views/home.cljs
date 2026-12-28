(ns jmshelby.monopoly-web.views.home
  (:require
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.sample :as sample]
   [jmshelby.monopoly-web.strategies :as strategies]
   [jmshelby.monopoly-web.views.board :refer [board]]
   [jmshelby.monopoly-web.views.parts :as parts]))

(defn- sample-result []
  (let [{:keys [players results]} sample/showdown
        [{:keys [player rate]} :as rows] (results/player-results players results)]
    [:div.panel
     [:h2 (str (:name player) " won " (js/Math.round rate) "% of " (count results) " games")]
     [parts/win-bars rows 25]
     [:p.dim.sm "The white line marks 25%, an even share for four players. Leo and Maya play the same strategy, so the gap between them is mostly luck."]]))

(defn- hero []
  [:section.hero
   [:div.col
    [:h1 "Which Monopoly strategy wins the most?"]
    [:p "Monopolyistics plays complete games of Monopoly between computer players, hundreds in a row. Each player has a name and its own way of playing. You pick who sits at the table and see who comes out ahead."]
    [:div.row
     [:a.button.go {:href (routes/url-for :showdown)} "Start a showdown"]
     [:a.button.quiet {:href (routes/url-for :watch)} "Watch one game"]]]
   [sample-result]])

(defn- how-it-works []
  [:section
   [:h2 "How it works"]
   [:div.how
    [:div
     [:h3 "Pick the players"]
     [:p.dim "Two to six, from careful savers to ruthless dealmakers. Two can share a strategy."]]
    [:div
     [:h3 "We play the games"]
     [:p.dim "Real rules: auctions, trades, mortgages, houses and bankruptcies, all in your browser."]]
    [:div
     [:h3 "See who wins, and why"]
     [:p.dim "Win rates, game length, auctions and more. One game is luck. Hundreds show who’s better."]]]])

(defn- watch-now!
  "Starts a game with the saved table, while the link opens Watch."
  [event]
  (when-not (parts/modified? event)
    (re-frame/dispatch [::events/watch-game])))

(defn- single-game []
  (let [{:keys [players turn turns]} sample/watched]
    [:section.watch-one
     [:div.col
      [:div.on-board
       [board sample/watched]
       ;; The board's own description says it too
       [:p.turn {:aria-hidden true} "Turn " turn [:small "of " turns]]]
      [:ul.key
       (for [{:keys [id name color]} players]
         ^{:key id} [:li [parts/seat-dot color] name])]]
     [:div.col
      [:h2 "Or watch one unfold"]
      [:p.dim "Follow a single game turn by turn: who owns what, who’s getting rich, and which squares everyone keeps landing on."]
      [:div [:a.button {:href (routes/url-for :watch) :on-click watch-now!} "Watch a game"]]]]))

(defn- how-tough
  "A strategy's difficulty, in words that say what's difficult."
  [difficulty]
  (case difficulty
    :easy   "Easy to beat"
    :medium "Fairly hard to beat"
    :hard   "Hard to beat"
    (str/capitalize (name difficulty))))

(defn- all-strategies []
  [:section
   [:h2 "The strategies"]
   [:div.folk
    (for [{:keys [id label difficulty description]} (strategies/entries)]
      ^{:key id}
      [:div.panel
       [:h3 label]
       [:p.dim.sm (how-tough difficulty)]
       [:p.sm description]])]])

(defn- lab []
  [:section.panel.row
   [:div
    [:h3 "Think you can beat them?"]
    [:p.dim "Write the code for your own player in the Lab and test it."]]
   [:a.button {:href (routes/url-for :lab)} "Open the Player Lab"]])

(defn home []
  [:div.wrap.home
   [hero]
   [how-it-works]
   [single-game]
   [all-strategies]
   [lab]])

(defmethod routes/panels :home [_] [home])
