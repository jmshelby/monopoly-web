(ns jmshelby.monopoly-web.game.results
  "Turns compact results from play/play-game into what the results screens
  show."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly.simulation :as sim]
   [jmshelby.monopoly-web.labels :as labels :refer [counted join-names money number with-unit]]
   [jmshelby.monopoly-web.strategies :as strategies]))

;; ======= Wording =============================

(defn- percent [x]
  (str (number x 1) "%"))

(defn- rate [n total]
  (if (pos? total) (/ (* 100 n) total) 0))

(defn- with-share [n total]
  (str (number n) " (" (percent (rate n total)) ")"))

(defn- duration [seconds]
  (if (< seconds 60)
    (with-unit (number seconds 1) "second")
    (let [seconds (js/Math.round seconds)]
      (str (quot seconds 60) " min " (rem seconds 60) " s"))))

(defn- average
  "Whole, unless it's small."
  [x]
  (number x (if (< x 10) 1 0)))

(defn pace
  "\"12.3 seconds · 81 games a second\". There's no speed if it was too quick to
  measure."
  [games ms]
  (let [seconds (/ ms 1000)]
    (cond-> (duration seconds)
      (pos? ms) (str " · " (with-unit (average (/ games seconds)) "game a second" "games a second")))))

(defn- from-to [{:keys [min max]}]
  (if (= min max)
    (number min)
    (str (number min) " to " (number max))))

(defn- range-text [{:keys [min max avg median] :as summary}]
  (str (from-to summary)
       (when (not= min max)
         (str ", typically " (number median) ", average " (average avg)))))

(defn strategy-label [id]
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

(defn whole-percent
  "Never says 0% or 100% when that's only nearly so. under and over are what to
  put before 1% and 99% instead."
  [x under over]
  (cond
    (< 0 x 1)    (str under "1%")
    (< 99 x 100) (str over "99%")
    :else        (str (js/Math.round x) "%")))

(defn headline [players results]
  (let [[{:keys [wins rate]} :as ranked] (player-results players results)
        leaders (->> ranked
                     (take-while #(= wins (:wins %)))
                     (map (comp :name :player)))
        share   (whole-percent rate "less than " "more than ")]
    (cond
      (zero? wins)   "No game finished with a winner"
      (next leaders) (str (join-names leaders) " are tied on " share)
      :else          (str (first leaders) " won " share " of the games"))))

(defn even-share
  "The percentage of all games each player would win if they were equals. Games
  without a winner leave less to share."
  [players results]
  (/ (rate (count (filter :winner results)) (count results))
     (count players)))

(defn without-winner
  "How many games had no winner, and why. Nil if there are none."
  [results]
  (let [games    (count results)
        unwon    (remove :winner results)
        n        (count unwon)
        one?     (= 1 n)
        limited? (some :hit-failsafe unwon)
        broken?  (some :had-exception unwon)]
    (when (pos? n)
      (str (cond
             (= 1 games) "The game had no winner."
             (= n games) (str "None of the " (number games) " games had a winner.")
             :else       (str (number n) " of the " (number games) " games had no winner."))
           (cond
             (and limited? broken?) " They went on too long or were ended by an error."
             limited?               (if one?
                                      " It went on too long and was stopped."
                                      " They went on too long and were stopped.")
             broken?                (if one?
                                      " It was ended by an error."
                                      " They were ended by errors."))))))

(def number-word
  {2 "two", 3 "three", 4 "four", 5 "five", 6 "six"})

(defn what-the-line-means
  "What the line across the bars is, and who only luck separates."
  [players results]
  (let [share (even-share players results)
        same  (->> (group-by (juxt :strategy :settings) players) vals (filter next))]
    (str/join " " (concat (when (pos? share)
                            [(str "The white line marks " (whole-percent share "<" ">") ", an even share "
                                  (when-not (every? :winner results) "of the rest ")
                                  "for " (number-word (count players)) " players.")])
                          (for [group same]
                            (str (join-names (map :name group))
                                 " play the same way, so any gap between them is mostly luck."))))))

(defn your-player
  "How the visitor's own player did in the Lab: a :headline, what to make of
  it as the :verdict, and the numbers as :rows of [label value]."
  [players results]
  (let [{:keys [wins rate]} (first (filter #(= :custom (get-in % [:player :strategy]))
                                           (player-results players results)))
        winners (count (filter :winner results))
        ratio   (when (pos? winners)
                  (/ (* wins (count players)) winners))]
    {:headline (str "Your player won " (whole-percent rate "less than " "more than ") " of the games")
     :verdict  (when ratio
                 (cond
                   (>= ratio 1.2) "Much better than an even share"
                   (>= ratio 1)   "An even share or a bit better"
                   (>= ratio 0.8) "Close to an even share, but not better"
                   :else          "Worse than an even share"))
     :rows     (cond-> [["Wins" (str (number wins) " of " (number (count results)) " (" (percent rate) ")")]]
                 ratio (conj ["An even share" (percent (even-share players results))]
                             ["Compared with that" (str (.toFixed ratio 2) "x")]))}))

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
  "The engine's statistics, plus the number of turns in a typical game of
  all (:typical-turns), in games with a winner (:turn-stats) and in games
  that went on too long (:failsafe-turn-stats)."
  [results duration-ms]
  (assoc (sim/calculate-statistics results (count results) duration-ms)
         :typical-turns       (:median (number-summary (map :turn-count results)))
         :turn-stats          (number-summary (map :turn-count (filter :has-winner results)))
         :failsafe-turn-stats (number-summary (map :turn-count (filter :hit-failsafe results)))))

;; ======= Report ==============================

(def ^:private nothing "–")

(defn- by-strategy
  "What each strategy in the game won. :of-even is how many times an even
  share that is for each of its players."
  [players results]
  (let [wins (frequencies (keep :winner results))
        even (even-share players results)]
    (for [strategy (distinct (map :strategy players))
          :let [its-players (filter #(= strategy (:strategy %)) players)
                n           (reduce + (map #(get wins (:id %) 0) its-players))
                each        (/ (rate n (count results)) (count its-players))]]
      {:strategy strategy
       :players  its-players
       :wins     n
       :rate     (rate n (count results))
       :each     each
       :of-even  (if (pos? even) (/ each even) 0)})))

(defn- wins-text [{:keys [wins rate]}]
  (str (percent rate) " (" (counted wins "win") ")"))

(defn- strategy-rows [strategies]
  (mapcat (fn [{:keys [strategy players each] :as won}]
            (cons [(if (= :custom strategy)
                     (strategy-label strategy)
                     (str (strategy-label strategy) " (" (join-names (map :name players)) ")"))
                   (wins-text won)]
                  (when (next players)
                    [["Each of them, on average" (percent each)]])))
          strategies))

(defn- turn-order-rows [results players]
  (concat
   (map (fn [place won]
          [place (wins-text won)])
        ["Went first" "Second" "Third" "Fourth" "Fifth" "Sixth"]
        (turn-order results))
   [["An even share" (percent (even-share players results))]]))

(defn- length-rows [{:keys [turn-stats]}]
  (for [[label k text] [["Typical" :median number]
                        ["Average" :avg average]
                        ["Shortest" :min number]
                        ["Longest" :max number]]]
    [label (if turn-stats (with-unit (text (k turn-stats)) "turn") nothing)]))

(defn- example-auction-rows [results players]
  (let [id->name (into {} (map (juxt :id :name)) players)]
    (for [{:keys [property winner winning-bid participants]} (take 3 (mapcat :sample-auctions results))
          :let [others (map id->name (remove #{winner} participants))]]
      [(str "Example: " (labels/property-label property))
       (str (id->name winner) " paid " (money winning-bid)
            (when (seq others)
              (str ", against " (join-names others))))])))

(defn- auction-rows
  [{:keys [auction-initiated-stats total-auctions-completed total-auctions-passed
           total-property-declined-auctions total-bankruptcy-auctions]}]
  [["In a typical game" (number (:median auction-initiated-stats))]
   ["Most in one game" (number (:max auction-initiated-stats))]
   ["Properties sold" (number total-auctions-completed)]
   ["Ended without a bid" (number total-auctions-passed)]
   ["Held because a player didn't buy" (number total-property-declined-auctions)]
   ["Held because of a bankruptcy" (number total-bankruptcy-auctions)]])

(def ^:private what-a-shortage-is
  (let [{:keys [houses hotels]} (get-in defs/board [:rules :building-limits])]
    (str "The bank has only " houses " houses and " hotels " hotels. "
         "It's a shortage when fewer than 5 houses, or no hotels, are left.")))

(defn- shortage-rows
  [{:keys [total-games games-with-building-shortages total-last-house-purchases total-last-hotel-purchases]}]
  [["Games with a shortage" (with-share games-with-building-shortages total-games)]
   ["Times the bank ran out of houses" (number total-last-house-purchases)]
   ["Times the bank ran out of hotels" (number total-last-hotel-purchases)]])

(defn- cut-short
  "The first ten rows, and how many more there are."
  [rows more-label]
  (let [more (- (count rows) 10)]
    (if (pos? more)
      (concat (take 10 rows) [[more-label (number more)]])
      rows)))

(def ^:private what-a-seed-is
  "A seed is the number that a game's dice, cards and other luck come from.")

(defn- seed-rows [games players]
  (let [by-id (into {} (map (juxt :id identity)) players)]
    (for [{:keys [seed seats]} games]
      [(str "Seed " seed)
       (str/join ", " (for [{:keys [name strategy]} (map by-id seats)]
                        (str name " (" (strategy-label strategy) ")")))])))

(defn- still-in-rows [games]
  (for [[still-in games] (sort (frequencies (map :active-player-count games)))]
    [(str (counted still-in "player") " still in") (counted games "game")]))

(defn- unfinished-rows [{:keys [total-games failsafe-games failsafe-turn-stats]} results players]
  (let [games (filter :hit-failsafe results)]
    (concat [["Games stopped" (with-share failsafe-games total-games)]]
            (still-in-rows games)
            [["Turns" (from-to failsafe-turn-stats)]]
            (cut-short (seed-rows games players) "More unfinished games"))))

(defn- error-rows [{:keys [total-games exception-messages exception-games]} results players]
  (let [games (filter :had-exception results)]
    (concat [["Games ended by an error" (with-share exception-games total-games)]]
            (still-in-rows games)
            (cut-short (for [[message games] exception-messages]
                         [(if (str/blank? message) "An error without a message" message)
                          (counted games "game")])
                       "Other kinds of error")
            (cut-short (seed-rows games players) "More games ended by an error"))))

(defn- game-numbers
  [{:keys [total-games games-with-winner duration-seconds games-per-second transaction-stats]} strategies]
  (concat
   [["Games played" (number total-games)]
    ["Games with a winner" (with-share games-with-winner total-games)]
    ["Time taken" (duration duration-seconds)]]
   (when (js/isFinite games-per-second)
     [["Games per second" (number games-per-second)]])
   (when (next strategies)
     (for [{:keys [strategy of-even]} strategies]
       [(str (strategy-label strategy) ", compared with an even share") (str (number of-even) "x")]))
   (for [[label k text] [["Rolls, payments, trades and other events in a typical game with a winner" :median number]
                         ["Average events in those games" :avg average]
                         ["Fewest events in those games" :min number]
                         ["Most events in those games" :max number]]]
     [label (if transaction-stats (text (k transaction-stats)) nothing)])))

(defn- auction-numbers
  [{:keys [total-games games-with-auctions auction-initiated-stats total-auctions-initiated
           auction-completion-rate auction-passed-rate
           avg-auctions-completed-per-game avg-auctions-passed-per-game
           property-declined-auction-occurrence-rate bankruptcy-auction-occurrence-rate
           total-bankruptcy-auctions property-declined-to-bankruptcy-auction-ratio
           total-purchases auction-to-purchase-ratio]}]
  [["Games with an auction" (with-share games-with-auctions total-games)]
   ["Auctions held" (number total-auctions-initiated)]
   ["Average auctions in a game" (average (:avg auction-initiated-stats))]
   ["Fewest auctions in a game" (number (:min auction-initiated-stats))]
   ["Auctions with a sale" (percent auction-completion-rate)]
   ["Average sales at auction in a game" (average avg-auctions-completed-per-game)]
   ["Auctions without a bid" (percent auction-passed-rate)]
   ["Average auctions without a bid in a game" (average avg-auctions-passed-per-game)]
   ["Games with an auction because a player didn't buy" (percent property-declined-auction-occurrence-rate)]
   ["Games with an auction because of a bankruptcy" (percent bankruptcy-auction-occurrence-rate)]
   ["Auctions because a player didn't buy, for each because of a bankruptcy"
    (if (pos? total-bankruptcy-auctions) (number property-declined-to-bankruptcy-auction-ratio) nothing)]
   ["Properties bought without an auction" (number total-purchases)]
   ["Auctions for each property bought without one" (number auction-to-purchase-ratio)]])

(defn- shortage-numbers
  [{:keys [total-house-shortage-transactions total-critical-house-shortages
           total-hotel-shortage-transactions total-shortage-periods max-shortage-duration-overall]}]
  ;; No usual length, because the engine's is wrong: https://github.com/jmshelby/monopoly/issues/50
  [["Buildings bought or sold with fewer than 5 houses left" (number total-house-shortage-transactions)]
   ["Buildings bought or sold with 2 houses or fewer left" (number total-critical-house-shortages)]
   ["Buildings bought or sold with no hotels left" (number total-hotel-shortage-transactions)]
   ["Times a shortage began" (number total-shortage-periods)]
   ["Buildings bought or sold in the longest shortage" (number max-shortage-duration-overall)]])

(defn- unfinished-numbers [{:keys [failsafe-turn-stats failsafe-transaction-stats]}]
  [["Typical turns in unfinished games" (number (:median failsafe-turn-stats))]
   ["Average turns in unfinished games" (average (:avg failsafe-turn-stats))]
   ["Events in unfinished games" (range-text failsafe-transaction-stats)]])

(defn report
  "The details behind the results, as [{:title :note :rows [[label value]]}]:
  what's fun to know first, the rest under More numbers. A note explains a
  section that needs it. players are the ones the games were played with.

  Sections with nothing to show are left out. While games are :running?, there
  are always the same rows in the same order, all with short values, and what
  can't be like that waits for the end."
  [stats results players & [{:keys [running?]}]]
  (when (seq results)
    (let [{:keys [games-with-winner games-with-auctions games-with-building-shortages
                  failsafe-games exception-games]} stats
          strategies   (cond->> (by-strategy players results)
                         (not running?) (sort-by :each >))
          winners?     (or running? (pos? games-with-winner))
          auctions?    (or running? (pos? games-with-auctions))
          shortages?   (or running? (pos? games-with-building-shortages))
          unfinished?  (and (not running?) (pos? failsafe-games))
          errors?      (and (not running?) (pos? exception-games))
          section      (fn [title note & rows]
                         (cond-> {:title title :rows (vec (apply concat rows))}
                           note (assoc :note note)))]
      (cond-> []
        (next strategies)
        (conj (section "By strategy" nil
                       (strategy-rows strategies)))

        winners?
        (conj (section "Does going first help?"
                       "If it didn't matter, each place would win about an even share. Small differences are luck."
                       (turn-order-rows results players))
              (section "Game length" "Only games with a winner are counted here."
                       (length-rows stats)))

        auctions?
        (conj (section "Auctions" nil
                       (auction-rows stats)
                       (when-not running? (example-auction-rows results players))))

        shortages?
        (conj (section "Building shortages" what-a-shortage-is
                       (shortage-rows stats)))

        unfinished?
        (conj (section "Unfinished games" (str "They went on too long, so they were stopped. " what-a-seed-is)
                       (unfinished-rows stats results players)))

        errors?
        (conj (section "Errors" (str "An error ended these games. " what-a-seed-is)
                       (error-rows stats results players)))

        true
        (conj (section "More numbers" nil
                       (game-numbers stats strategies)
                       (when auctions? (auction-numbers stats))
                       (when shortages? (shortage-numbers stats))
                       (when unfinished? (unfinished-numbers stats))))))))
