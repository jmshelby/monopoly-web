(ns jmshelby.monopoly-web.game.results-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.string :as str]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.game.results :as r]))

(def ps
  [{:id "l" :name "Leo" :color 0 :strategy :shark :settings {}}
   {:id "m" :name "Maya" :color 1 :strategy :shark :settings {}}
   {:id "n" :name "Nina" :color 2 :strategy :steady :settings {}}
   {:id "o" :name "Omar" :color 3 :strategy :impulsive :settings {}}])

(def quiet-building
  {:building-transaction-count 30 :house-shortage-transactions 0 :hotel-shortage-transactions 0
   :critical-house-shortage-transactions 0 :last-house-purchases 0 :last-hotel-purchases 0
   :total-shortage-periods 0 :max-shortage-duration 0 :avg-shortage-duration nil
   :had-building-shortages false})

(defn- game
  "A compact result. Without a :winner, two players are still in."
  [{:keys [winner seats auction-initiated-count] :or {seats ["l" "m" "n" "o"]} :as given}]
  (let [strategy-of (into {} (map (juxt :id :strategy)) ps)]
    (merge {:seed 1 :seats seats :winner nil
            :has-winner (some? winner)
            :winner-id (when winner (nth ["A" "B" "C" "D"] (.indexOf seats winner)))
            :winner-profile (strategy-of winner)
            :seat-profiles (mapv strategy-of seats)
            :active-player-count (if winner 1 2)
            :failed-to-complete (nil? winner)
            :transaction-count 700 :turn-count 180
            :hit-failsafe false :had-exception false :exception-message nil
            :has-auctions (pos? (or auction-initiated-count 0))
            :auction-initiated-count 0 :auction-completed-count 0 :auction-passed-count 0
            :property-declined-auction-count 0 :bankruptcy-auction-count 0
            :purchase-count 20 :sample-auctions []
            :building-scarcity quiet-building}
           given)))

(def rs   (mapv #(game {:winner %}) ["l" "m" "l" nil "l"]))
(def tied (mapv #(game {:winner %}) ["l" "m"]))
(def none (mapv #(game {:winner %}) [nil nil]))

(deftest per-player
  (is (= [["Leo" 3 60.0] ["Maya" 1 20.0] ["Nina" 0 0] ["Omar" 0 0]]
         (map (juxt (comp :name :player) :wins :rate) (r/player-results ps rs))))
  (is (= ps (map :player (r/player-results ps rs))))
  (is (= ["Omar" "Leo" "Maya" "Nina"]
         (map (comp :name :player) (r/player-results ps [(game {:winner "o"})]))))
  (is (= [0 0 0 0] (map :rate (r/player-results ps [])))))

(deftest headlines
  (is (= "Leo won 60% of the games" (r/headline ps rs)))
  (is (= "Leo and Maya are tied on 50%" (r/headline ps tied)))
  (is (= "Leo, Maya and Nina are tied on 33%" (r/headline ps (map #(game {:winner %}) ["l" "m" "n"]))))
  (is (= "No game finished with a winner" (r/headline ps none)))
  (is (= "No game finished with a winner" (r/headline ps [])))
  (testing "a few wins never read as none, nor nearly all as all"
    (let [games (fn [leo nobody] (concat (repeat leo (game {:winner "l"})) (repeat nobody (game {}))))]
      (is (= "Leo won less than 1% of the games" (r/headline ps (games 1 499))))
      (is (= "Leo won more than 99% of the games" (r/headline ps (games 499 1))))
      (is (= "Leo won 100% of the games" (r/headline ps (games 3 0)))))))

(deftest by-turn-order
  (is (= [{:position 0 :wins 2 :rate 40} {:position 1 :wins 0 :rate 0}
          {:position 2 :wins 1 :rate 20} {:position 3 :wins 1 :rate 20}]
         (r/turn-order [(game {:winner "l"})
                        (game {:winner "o" :seats ["o" "n" "m" "l"]})
                        (game {:winner "l" :seats ["o" "n" "l" "m"]})
                        (game {:winner "n" :seats ["o" "l" "m" "n"]})
                        (game {})])))
  (is (empty? (r/turn-order []))))

(def eventful
  [(game {:winner "l" :turn-count 70 :transaction-count 200
          :auction-initiated-count 4 :auction-completed-count 3 :auction-passed-count 1
          :property-declined-auction-count 3 :bankruptcy-auction-count 1
          :sample-auctions [{:property :boardwalk :winner "l" :winning-bid 1300 :participants ["m" "l" "o"]}
                            {:property :b&o-railroad :winner "n" :winning-bid 90 :participants ["n" "o"]}]
          :building-scarcity {:building-transaction-count 60 :house-shortage-transactions 9
                              :hotel-shortage-transactions 5 :critical-house-shortage-transactions 4
                              :last-house-purchases 3 :last-hotel-purchases 1 :total-shortage-periods 2
                              :max-shortage-duration 7 :avg-shortage-duration 3.5
                              :had-building-shortages true}})
   (game {:winner "l" :seats ["m" "l" "o" "n"] :turn-count 100 :transaction-count 1000})
   (game {:winner "l" :turn-count 90 :transaction-count 300
          :auction-initiated-count 1 :auction-completed-count 1 :property-declined-auction-count 1
          :sample-auctions [{:property :park-place :winner "m" :winning-bid 10.5 :participants ["m"]}]})
   (game {:winner "m" :turn-count 530 :transaction-count 1500})
   (game {:winner "o" :turn-count 110 :transaction-count 500})
   (game {:seed 11 :hit-failsafe true :active-player-count 3 :turn-count 600 :transaction-count 2400})
   (game {:seed 22 :had-exception true :exception-message "boom (line 4)" :turn-count 5 :transaction-count 20
          :seats ["o" "m" "l" "n"]})
   (game {:seed 33 :had-exception true :exception-message "boom (line 4)" :turn-count 6 :transaction-count 21})])

(defn- shape
  "The keys at every level."
  [x]
  (cond
    (map? x)    (into {} (map (fn [[k v]] [k (shape v)])) x)
    (vector? x) (set (map shape x))))

(def real-games
  (delay (mapv #(play/play-game ps % nil) [42 7])))

(deftest hand-written-results-look-like-real-ones
  (let [real (first @real-games)]
    (is (seq (:sample-auctions real)))
    (is (= (shape real) (shape (first eventful))))
    (is (= (shape (assoc real :sample-auctions [])) (shape (game {}))))))

(deftest full-report
  (is (= [{:title "By strategy"
           :rows [["Shark (Leo and Maya)" "50% (4 wins), or 25% each, 1x an even share of 25%"]
                  ["Impulsive (Omar)" "12.5% (1 win), 0.5x an even share of 25%"]
                  ["Steady (Nina)" "0% (0 wins), 0x an even share of 25%"]]}
          {:title "Does going first help?"
           :rows [["Went first" "25% (2 wins)"]
                  ["Second" "25% (2 wins)"]
                  ["Third" "0% (0 wins)"]
                  ["Fourth" "12.5% (1 win)"]]}
          {:title "Game length"
           :rows [["Games with a winner, the only ones counted here" "5 (62.5%)"]
                  ["Shortest" "70 turns"]
                  ["Typical" "100 turns"]
                  ["Average" "180 turns"]
                  ["Longest" "530 turns"]
                  ["Rolls, payments, trades and other events in a game" "200 to 1,500, typically 500, average 700"]]}
          {:title "Auctions"
           :rows [["Games with an auction" "2 (25%)"]
                  ["Auctions started" "5"]
                  ["Auctions in a game" "0 to 4, typically 0, average 0.63"]
                  ["Sold" "4 (80%), or 0.5 a game"]
                  ["No bids" "1 (20%), or 0.13 a game"]
                  ["Started when a player didn't buy the property they landed on" "4, in 25% of games"]
                  ["Started by a bankruptcy" "1, in 12.5% of games"]
                  ["Auctions started when a player didn't buy, for each started by a bankruptcy" "4"]
                  ["Properties bought without an auction" "160"]
                  ["Auctions for each property bought without one" "0.03"]
                  ["Example: Boardwalk" "Leo for $1,300, with Maya and Omar also in the game"]
                  ["Example: B&O Railroad" "Nina for $90, with Omar also in the game"]
                  ["Example: Park Place" "Maya for $10.50"]]}
          {:title "Building shortages"
           :rows [["Games with a shortage" "1 (12.5%)"]
                  ["Buildings bought or sold with fewer than 5 houses left" "9"]
                  ["Buildings bought or sold with 2 houses or fewer left" "4"]
                  ["Buildings bought or sold with no hotels left" "5"]
                  ["Times the last house was bought" "3"]
                  ["Times the last hotel was bought" "1"]
                  ["Times a shortage began" "2"]
                  ["Buildings bought or sold in the longest shortage" "7"]]}
          {:title "Unfinished games"
           :rows [["Games without a winner" "3 (37.5%)"]
                  ["Stopped at the turn limit" "1 (12.5%)"]
                  ["Ended by an error" "2 (25%)"]
                  ["2 players still in" "2 (25%)"]
                  ["3 players still in" "1 (12.5%)"]
                  ["Turns in games stopped at the limit" "600 to 600, typically 600, average 600"]
                  ["Events in games stopped at the limit" "2,400 to 2,400, typically 2,400, average 2,400"]]}
          {:title "Errors and seeds"
           :rows [["boom (line 4)" "2 games (100% of errors)"]
                  ["Seed 22, ended by an error" "Omar (Impulsive), Maya (Shark), Leo (Shark), Nina (Steady)"]
                  ["Seed 33, ended by an error" "Leo (Shark), Maya (Shark), Nina (Steady), Omar (Impulsive)"]
                  ["Seed 11, stopped at the turn limit" "Leo (Shark), Maya (Shark), Nina (Steady), Omar (Impulsive)"]]}
          {:title "Speed"
           :rows [["Games played" "8"]
                  ["Time taken" "12.5 seconds"]
                  ["Games per second" "0.64"]]}]
         (r/report (r/stats eventful 12500) eventful ps))))

(defn- report-of [results players]
  (r/report (r/stats results 90000) results players))

(defn- titles [report] (map :title report))

(defn- rows [report title]
  (:rows (first (filter #(= title (:title %)) report))))

(deftest sections-with-nothing-to-show-are-left-out
  (is (empty? (report-of [] ps)))
  (is (= ["By strategy" "Does going first help?" "Game length" "Speed"]
         (titles (report-of tied ps))))
  (is (= ["Unfinished games" "Errors and seeds" "Speed"]
         (titles (report-of [(game {:hit-failsafe true :seat-profiles [:shark :shark :shark :shark]})]
                            (mapv #(assoc % :strategy :shark) ps))))))

(deftest your-own-player-in-the-report
  (let [you     (conj (subvec ps 1) {:id "you" :name "You" :color 0 :strategy :custom :settings {}})
        results [(merge (game {:winner "m" :seats ["m" "n" "o" "you"]})
                        {:winner "you" :winner-id "D" :winner-profile :custom
                         :seat-profiles [:shark :steady :impulsive :custom]})
                 (merge (game {:seats ["m" "n" "o" "you"] :had-exception true :exception-message "boom"})
                        {:seat-profiles [:shark :steady :impulsive :custom]})]
        report  (report-of results you)]
    (is (= ["Your player" "50% (1 win), 2x an even share of 25%"] (first (rows report "By strategy"))))
    (is (= 4 (count (rows report "By strategy"))))
    (is (= "Maya (Shark), Nina (Steady), Omar (Impulsive), You (Your player)"
           (second (second (rows report "Errors and seeds")))))))

(deftest long-lists-are-cut-short
  (let [errors  (map #(game {:seed % :had-exception true :exception-message (str "error " %)}) (range 1 13))
        limited (map #(game {:seed % :hit-failsafe true}) (range 101 112))
        shown   (rows (report-of (concat errors limited) ps) "Errors and seeds")]
    (is (= 10 (count (filter #(re-find #"^error \d+$" (first %)) shown))))
    (is (= (concat [["Other kinds of error" "2"]]
                   (for [n (range 1 11)] [(str "Seed " n ", ended by an error")])
                   [["More games ended by an error" "2"]]
                   (for [n (range 101 111)] [(str "Seed " n ", stopped at the turn limit")])
                   [["More games stopped at the turn limit" "1"]])
           (for [[label value] (drop 10 shown)]
             (if (str/starts-with? label "Seed") [label] [label value]))))))

(deftest errors-without-a-message
  (is (= ["An error without a message" "1 game (100% of errors)"]
         (first (rows (report-of [(game {:had-exception true :exception-message ""})] ps) "Errors and seeds")))))

(deftest time-taken
  (doseq [[ms text] {949 "0.9 seconds" 950 "1 second" 1000 "1 second" 1049 "1 second"
                     1500 "1.5 seconds" 90000 "1 min 30 s"}]
    (is (= text (second (second (rows (r/report (r/stats tied ms) tied ps) "Speed"))))))
  (testing "a run too quick to measure has no speed"
    (is (= [["Games played" "2"] ["Time taken" "0 seconds"]]
           (rows (r/report (r/stats tied 0) tied ps) "Speed")))))

(deftest report-of-real-games
  (let [results @real-games
        report  (r/report (r/stats results 2000) results ps)]
    (is (every? string? (mapcat (comp flatten :rows) report)))
    (is (not-any? #(re-find #"NaN|Infinity|null|undefined|:" (str/replace % "Example:" ""))
                  (mapcat (comp flatten :rows) report)))
    (is (= 100 (reduce + (map :rate (r/player-results ps results)))))
    (is (= 100 (reduce + (map :rate (r/turn-order results)))))))
