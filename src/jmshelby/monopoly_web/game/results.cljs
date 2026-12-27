(ns jmshelby.monopoly-web.game.results
  "Turns compact results from play/play-game into what the results screens
  show."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly.simulation :as sim]
   [jmshelby.monopoly-web.labels :as labels]
   [jmshelby.monopoly-web.strategies :as strategies]))

;; ======= Wording =============================

(defn- number
  ([x] (number x 2))
  ([x max-decimals]
   (.toLocaleString x "en-US" #js {:maximumFractionDigits max-decimals})))

(defn- percent [x]
  (str (number x 1) "%"))

(defn- rate [n total]
  (if (pos? total) (/ (* 100 n) total) 0))

(defn- with-share [n total]
  (str (number n) " (" (percent (rate n total)) ")"))

(defn- counted [n word]
  (str (number n) " " word (when (not= 1 n) "s")))

(defn- join-names [names]
  (if (next names)
    (str (str/join ", " (butlast names)) " and " (last names))
    (first names)))

(defn- duration [seconds]
  (if (< seconds 60)
    (str (number seconds 1) " seconds")
    (let [seconds (js/Math.round seconds)]
      (str (quot seconds 60) " min " (rem seconds 60) " s"))))

(defn- range-text [{:keys [min max avg median]}]
  (str (number min) " to " (number max) ", typically " (number median) ", average " (number avg)))

(defn- strategy-label [id]
  (if (= :custom id)
    "Your player"
    (:label (strategies/entry id))))

;; ======= Results =============================

(defn player-results
  "Each player's wins, and their share of all games played, most wins first."
  [players results]
  (let [wins (frequencies (map :winner results))]
    (->> players
         (map (fn [{:keys [id] :as player}]
                (let [n (get wins id 0)]
                  {:player player :wins n :rate (rate n (count results))})))
         (sort-by :wins >)
         vec)))

(defn- whole-percent [x]
  (cond
    (< 0 x 1)    "less than 1%"
    (< 99 x 100) "more than 99%"
    :else        (str (js/Math.round x) "%")))

(defn headline [players results]
  (let [[{:keys [wins rate]} :as ranked] (player-results players results)
        leaders (->> ranked
                     (take-while #(= wins (:wins %)))
                     (map (comp :name :player)))]
    (cond
      (zero? wins)   "No game finished with a winner"
      (next leaders) (str (join-names leaders) " are tied on " (whole-percent rate))
      :else          (str (first leaders) " won " (whole-percent rate) " of the games"))))

(defn turn-order
  "Wins for each place in the playing order. Position 0 goes first."
  [results]
  (let [wins (frequencies (keep (fn [{:keys [seats winner]}]
                                  (when winner (.indexOf seats winner)))
                                results))]
    (vec (for [position (range (count (:seats (first results))))
               :let [n (get wins position 0)]]
           {:position position :wins n :rate (rate n (count results))}))))

(defn- number-summary
  "The same shape as the engine's own summaries, with the same median."
  [xs]
  (when (seq xs)
    {:min    (apply min xs)
     :max    (apply max xs)
     :avg    (/ (reduce + xs) (count xs))
     :median (nth (sort xs) (quot (count xs) 2))}))

(defn stats
  "The engine's statistics, plus the number of turns in games with a
  winner (:turn-stats) and in games that hit the limit
  (:failsafe-turn-stats)."
  [results duration-ms]
  (assoc (sim/calculate-statistics results (count results) duration-ms)
         :turn-stats          (number-summary (map :turn-count (filter :has-winner results)))
         :failsafe-turn-stats (number-summary (map :turn-count (filter :hit-failsafe results)))))

;; ======= Report ==============================

(defn- strategy-rows
  "Nothing if everyone plays the same strategy."
  [{:keys [profile-stats total-games]} players]
  (when (next profile-stats)
    (for [{:keys [profile wins win-rate fair-rate vs-fair]} profile-stats
          :let [names (map :name (filter #(= profile (:strategy %)) players))]]
      [(if (= :custom profile)
         (strategy-label profile)
         (str (strategy-label profile) " (" (join-names names) ")"))
       (str (percent (rate wins total-games)) " (" (counted wins "win") ")"
            (when (next names) (str ", or " (percent win-rate) " each"))
            ", " (number vs-fair) "x an even share of " (percent fair-rate))])))

(defn- turn-order-rows [{:keys [games-with-winner]} results]
  (when (pos? games-with-winner)
    (map (fn [place {:keys [wins rate]}]
           [place (str (percent rate) " (" (counted wins "win") ")")])
         ["Went first" "Second" "Third" "Fourth" "Fifth" "Sixth"]
         (turn-order results))))

(defn- length-rows [{:keys [total-games games-with-winner turn-stats transaction-stats]}]
  (when turn-stats
    [["Games with a winner" (with-share games-with-winner total-games)]
     ["Shortest" (counted (:min turn-stats) "turn")]
     ["Typical" (counted (:median turn-stats) "turn")]
     ["Average" (counted (:avg turn-stats) "turn")]
     ["Longest" (counted (:max turn-stats) "turn")]
     ["Rolls, payments, trades and other events in a game" (range-text transaction-stats)]]))

(defn- sample-auction-rows [results players]
  (let [id->name (into {} (map (juxt :id :name)) players)]
    (for [{:keys [property winner winning-bid participants]} (take 3 (mapcat :sample-auctions results))
          :let [others (keep id->name (remove #{winner} participants))]]
      [(str "Example: " (labels/property-label property))
       (str (id->name winner) " for $" (number winning-bid)
            (when (seq others) (str ", against " (join-names others))))])))

(defn- auction-rows
  [{:keys [total-games games-with-auctions auction-initiated-stats
           total-auctions-initiated total-auctions-completed total-auctions-passed
           auction-completion-rate auction-passed-rate
           avg-auctions-completed-per-game avg-auctions-passed-per-game
           total-property-declined-auctions property-declined-auction-occurrence-rate
           total-bankruptcy-auctions bankruptcy-auction-occurrence-rate
           property-declined-to-bankruptcy-auction-ratio
           total-purchases auction-to-purchase-ratio]}
   results players]
  (when (pos? games-with-auctions)
    (concat
     [["Games with an auction" (with-share games-with-auctions total-games)]
      ["Auctions started" (number total-auctions-initiated)]
      ["Auctions in a game" (range-text auction-initiated-stats)]
      ["Sold" (str (number total-auctions-completed) " (" (percent auction-completion-rate) "), or "
                   (number avg-auctions-completed-per-game) " a game")]
      ["No bids" (str (number total-auctions-passed) " (" (percent auction-passed-rate) "), or "
                      (number avg-auctions-passed-per-game) " a game")]
      ["Started when a player turned a property down"
       (str (number total-property-declined-auctions) ", in "
            (percent property-declined-auction-occurrence-rate) " of games")]
      ["Started by a bankruptcy"
       (str (number total-bankruptcy-auctions) ", in "
            (percent bankruptcy-auction-occurrence-rate) " of games")]]
     (when (pos? total-bankruptcy-auctions)
       [["Turned-down properties for each one from a bankruptcy"
         (number property-declined-to-bankruptcy-auction-ratio)]])
     [["Properties bought without an auction" (number total-purchases)]
      ["Auctions for each property bought without one" (number auction-to-purchase-ratio)]]
     (sample-auction-rows results players))))

(defn- shortage-rows
  [{:keys [total-games games-with-building-shortages
           total-house-shortage-transactions total-critical-house-shortages
           total-hotel-shortage-transactions total-last-house-purchases
           total-last-hotel-purchases total-shortage-periods
           max-shortage-duration-overall avg-shortage-duration-per-game]}]
  (when (pos? games-with-building-shortages)
    (cond-> [["Games with a shortage" (with-share games-with-building-shortages total-games)]
             ["Buildings bought or sold with fewer than 5 houses left" (number total-house-shortage-transactions)]
             ["Buildings bought or sold with 2 houses or fewer left" (number total-critical-house-shortages)]
             ["Buildings bought or sold with no hotels left" (number total-hotel-shortage-transactions)]
             ["Times the last house was bought" (number total-last-house-purchases)]
             ["Times the last hotel was bought" (number total-last-hotel-purchases)]
             ["Times a shortage began" (number total-shortage-periods)]
             ["Buildings bought or sold in the longest shortage" (number max-shortage-duration-overall)]]
      ;; Workaround for a core issue: the engine divides each game's longest shortage
      ;; by its number of shortages, which isn't an average, so call it rough
      avg-shortage-duration-per-game
      (conj ["Buildings bought or sold in a usual shortage, roughly" (number avg-shortage-duration-per-game)]))))

(defn- unfinished-rows
  [{:keys [total-games games-without-winner failsafe-games exception-games
           incomplete-game-breakdown failsafe-turn-stats failsafe-transaction-stats]}]
  (when (pos? games-without-winner)
    (concat
     [["Games without a winner" (with-share games-without-winner total-games)]]
     (when (pos? failsafe-games)
       [["Stopped at the turn limit" (with-share failsafe-games total-games)]])
     (when (pos? exception-games)
       [["Ended by an error" (with-share exception-games total-games)]])
     (for [[still-in games] incomplete-game-breakdown]
       [(str (counted still-in "player") " still in") (with-share games total-games)])
     (when failsafe-turn-stats
       [["Turns in games stopped at the limit" (range-text failsafe-turn-stats)]
        ["Events in games stopped at the limit" (range-text failsafe-transaction-stats)]]))))

(defn- cut-short
  "The first ten rows, and how many more there are."
  [rows more-label]
  (let [more (- (count rows) 10)]
    (if (pos? more)
      (concat (take 10 rows) [[more-label (number more)]])
      rows)))

(defn- seed-rows [games ending players]
  (let [by-id (into {} (map (juxt :id identity)) players)]
    (for [{:keys [seed seats]} games]
      [(str "Seed " seed ", " ending)
       (str/join ", " (for [{:keys [name strategy]} (map by-id seats)]
                        (str name " (" (strategy-label strategy) ")")))])))

(defn- error-rows [{:keys [exception-messages exception-games]} results players]
  (concat
   (cut-short (for [[message games] exception-messages]
                [message (str (counted games "game") " (" (percent (rate games exception-games)) " of errors)")])
              "Other kinds of error")
   (cut-short (seed-rows (filter :had-exception results) "ended by an error" players)
              "More games ended by an error")
   (cut-short (seed-rows (filter :hit-failsafe results) "stopped at the turn limit" players)
              "More games stopped at the turn limit")))

(defn- speed-rows [{:keys [total-games duration-seconds games-per-second]}]
  (cond-> [["Games played" (number total-games)]
           ["Time taken" (duration duration-seconds)]]
    (js/isFinite games-per-second) (conj ["Games per second" (number games-per-second)])))

(defn report
  "The details behind the results, as [{:title :rows [[label value]]}].
  Sections with nothing to show are left out. players are the ones the
  games were played with."
  [stats results players]
  (when (seq results)
    (vec (for [[title rows] [["By strategy" (strategy-rows stats players)]
                             ["Does going first help?" (turn-order-rows stats results)]
                             ["Game length" (length-rows stats)]
                             ["Auctions" (auction-rows stats results players)]
                             ["Building shortages" (shortage-rows stats)]
                             ["Unfinished games" (unfinished-rows stats)]
                             ["Errors and seeds" (error-rows stats results players)]
                             ["Speed" (speed-rows stats)]]
               :when (seq rows)]
           {:title title :rows (vec rows)}))))
