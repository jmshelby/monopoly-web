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
           :rows [["Shark (Leo and Maya)" "50% (4 wins)"]
                  ["Each of them, on average" "25%"]
                  ["Impulsive (Omar)" "12.5% (1 win)"]
                  ["Steady (Nina)" "0% (0 wins)"]]}
          {:title "Does going first help?"
           :note "If it didn't matter, each place would win about an even share. Small differences are luck."
           :rows [["Went first" "25% (2 wins)"]
                  ["Second" "25% (2 wins)"]
                  ["Third" "0% (0 wins)"]
                  ["Fourth" "12.5% (1 win)"]
                  ["An even share" "15.6%"]]}
          {:title "Game length"
           :note "Only games with a winner are counted here."
           :rows [["Typical" "100 turns"]
                  ["Average" "180 turns"]
                  ["Shortest" "70 turns"]
                  ["Longest" "530 turns"]]}
          {:title "Auctions"
           :rows [["In a typical game" "0"]
                  ["Most in one game" "4"]
                  ["Properties sold" "4"]
                  ["Ended without a bid" "1"]
                  ["Held because a player didn't buy" "4"]
                  ["Held because of a bankruptcy" "1"]
                  ["Example: Boardwalk" "Leo paid $1,300, against Maya and Omar"]
                  ["Example: B&O Railroad" "Nina paid $90, against Omar"]
                  ["Example: Park Place" "Maya paid $10.50"]]}
          {:title "Building shortages"
           :note "The bank has only 32 houses and 12 hotels. It's a shortage when fewer than 5 houses, or no hotels, are left."
           :rows [["Games with a shortage" "1 (12.5%)"]
                  ["Times the bank ran out of houses" "3"]
                  ["Times the bank ran out of hotels" "1"]]}
          {:title "Unfinished games"
           :note "They went on too long, so they were stopped. A seed is the number that a game's dice, cards and other luck come from."
           :rows [["Games stopped" "1 (12.5%)"]
                  ["3 players still in" "1 game"]
                  ["Turns" "600"]
                  ["Seed 11" "Leo (Shark), Maya (Shark), Nina (Steady), Omar (Impulsive)"]]}
          {:title "Errors"
           :note "An error ended these games. A seed is the number that a game's dice, cards and other luck come from."
           :rows [["Games ended by an error" "2 (25%)"]
                  ["2 players still in" "2 games"]
                  ["boom (line 4)" "2 games"]
                  ["Seed 22" "Omar (Impulsive), Maya (Shark), Leo (Shark), Nina (Steady)"]
                  ["Seed 33" "Leo (Shark), Maya (Shark), Nina (Steady), Omar (Impulsive)"]]}
          {:title "More numbers"
           :rows [["Games played" "8"]
                  ["Games with a winner" "5 (62.5%)"]
                  ["Time taken" "12.5 seconds"]
                  ["Games per second" "0.64"]
                  ["Shark, compared with an even share" "1.6x"]
                  ["Impulsive, compared with an even share" "0.8x"]
                  ["Steady, compared with an even share" "0x"]
                  ["Rolls, payments, trades and other events in a typical game with a winner" "500"]
                  ["Average events in those games" "700"]
                  ["Fewest events in those games" "200"]
                  ["Most events in those games" "1,500"]
                  ["Games with an auction" "2 (25%)"]
                  ["Auctions held" "5"]
                  ["Average auctions in a game" "0.6"]
                  ["Fewest auctions in a game" "0"]
                  ["Auctions with a sale" "80%"]
                  ["Average sales at auction in a game" "0.5"]
                  ["Auctions without a bid" "20%"]
                  ["Average auctions without a bid in a game" "0.1"]
                  ["Games with an auction because a player didn't buy" "25%"]
                  ["Games with an auction because of a bankruptcy" "12.5%"]
                  ["Auctions because a player didn't buy, for each because of a bankruptcy" "4"]
                  ["Properties bought without an auction" "160"]
                  ["Auctions for each property bought without one" "0.03"]
                  ["Buildings bought or sold with fewer than 5 houses left" "9"]
                  ["Buildings bought or sold with 2 houses or fewer left" "4"]
                  ["Buildings bought or sold with no hotels left" "5"]
                  ["Times a shortage began" "2"]
                  ["Buildings bought or sold in the longest shortage" "7"]
                  ["Typical turns in unfinished games" "600"]
                  ["Average turns in unfinished games" "600"]
                  ["Events in unfinished games" "2,400"]]}]
         (r/report (r/stats eventful 12500) eventful ps))))

(defn- report-of [results players]
  (r/report (r/stats results 90000) results players))

(defn- titles [report] (map :title report))

(defn- rows [report title]
  (:rows (first (filter #(= title (:title %)) report))))

(deftest sections-with-nothing-to-show-are-left-out
  (is (empty? (report-of [] ps)))
  (is (= ["By strategy" "Does going first help?" "Game length" "More numbers"]
         (titles (report-of tied ps))))
  (is (= ["Unfinished games" "More numbers"]
         (titles (report-of [(game {:hit-failsafe true :seat-profiles [:shark :shark :shark :shark]})]
                            (mapv #(assoc % :strategy :shark) ps)))))
  (testing "nor numbers about them"
    (is (not-any? #(re-find #"auction|shortage|Buildings|unfinished" (first %))
                  (rows (report-of tied ps) "More numbers")))))

(deftest several-unfinished-games
  (let [long-game (fn [seed turns events still-in]
                    (game {:seed seed :hit-failsafe true :turn-count turns :transaction-count events
                           :active-player-count still-in}))
        report    (report-of (into [(game {:winner "l"}) (game {:winner "l"}) (game {:winner "m"})]
                                   [(long-game 5 772 2380 2) (long-game 6 817 2490 3) (long-game 7 780 2400 2)])
                             ps)]
    (is (= [["Games stopped" "3 (50%)"] ["2 players still in" "2 games"] ["3 players still in" "1 game"]
            ["Turns" "772 to 817"]]
           (take 4 (rows report "Unfinished games"))))
    (is (= [["Typical turns in unfinished games" "780"]
            ["Average turns in unfinished games" "790"]
            ["Events in unfinished games" "2,380 to 2,490, typically 2,400, average 2,423"]]
           (take-last 3 (rows report "More numbers"))))))

(deftest while-games-run-the-report-keeps-its-shape
  (let [running (fn [results] (r/report (r/stats results 5000) results ps {:running? true}))
        shape   (fn [results]
                  (for [{:keys [title note rows]} (running results)]
                    [title note (map first rows)]))]
    (is (= 1 (count (distinct (map shape [none [(game {:winner "o"})] (repeat 9 (game {:winner "n"})) eventful])))))
    (is (= ["By strategy" "Does going first help?" "Game length" "Auctions" "Building shortages" "More numbers"]
           (map first (shape eventful))))
    (testing "with strategies in the order of the table"
      (is (= ["Shark (Leo and Maya)" "Each of them, on average" "Steady (Nina)" "Impulsive (Omar)"]
             (last (first (shape eventful))))))
    (testing "and values short enough to stay on one line"
      (is (every? #(<= (count %) 16) (mapcat #(map second (:rows %)) (running eventful)))))
    (testing "also when there's nothing to say yet"
      (is (= ["–" "–" "–" "–"] (map second (rows (running none) "Game length")))))))

(deftest your-own-player-in-the-report
  (let [you     (conj (subvec ps 1) {:id "you" :name "You" :color 0 :strategy :custom :settings {}})
        results [(merge (game {:winner "m" :seats ["m" "n" "o" "you"]})
                        {:winner "you" :winner-id "D" :winner-profile :custom
                         :seat-profiles [:shark :steady :impulsive :custom]})
                 (merge (game {:seats ["m" "n" "o" "you"] :had-exception true :exception-message "boom"})
                        {:seat-profiles [:shark :steady :impulsive :custom]})]
        report  (report-of results you)]
    (is (= ["Your player" "50% (1 win)"] (first (rows report "By strategy"))))
    (is (= 4 (count (rows report "By strategy"))))
    (is (some #{["Your player, compared with an even share" "4x"]} (rows report "More numbers")))
    (is (= "Maya (Shark), Nina (Steady), Omar (Impulsive), You (Your player)"
           (second (last (rows report "Errors")))))))

(deftest long-lists-are-cut-short
  (let [errors  (map #(game {:seed % :had-exception true :exception-message (str "error " %)}) (range 1 13))
        limited (map #(game {:seed % :hit-failsafe true}) (range 101 112))
        report  (report-of (concat errors limited) ps)
        shown   (rows report "Errors")]
    (is (= 10 (count (filter #(re-find #"^error \d+$" (first %)) shown))))
    (is (some #{["Other kinds of error" "2"]} shown))
    (is (= (range 1 11) (keep #(some-> (re-find #"^Seed (\d+)$" (first %)) second js/parseInt) shown)))
    (is (= ["More games ended by an error" "2"] (last shown)))
    (is (= 10 (count (filter #(str/starts-with? (first %) "Seed ") (rows report "Unfinished games")))))
    (is (= ["More unfinished games" "1"] (last (rows report "Unfinished games"))))))

(deftest errors-without-a-message
  (is (some #{["An error without a message" "1 game"]}
            (rows (report-of [(game {:had-exception true :exception-message ""})] ps) "Errors"))))

(deftest time-taken
  (doseq [[ms text] {949 "0.9 seconds" 950 "1 second" 1000 "1 second" 1049 "1 second"
                     1500 "1.5 seconds" 90000 "1 min 30 s"}]
    (is (some #{["Time taken" text]} (rows (r/report (r/stats tied ms) tied ps) "More numbers"))))
  (testing "a run too quick to measure has no speed"
    (let [rows (rows (r/report (r/stats tied 0) tied ps) "More numbers")]
      (is (some #{["Time taken" "0 seconds"]} rows))
      (is (not-any? #{"Games per second"} (map first rows))))))

(deftest how-fast-games-went
  (doseq [[[games ms] text] {[1000 12300]   "12.3 seconds · 81 games a second"
                             [10000 149500] "2 min 30 s · 67 games a second"
                             [3 2000]       "2 seconds · 1.5 games a second"
                             [1 1000]       "1 second · 1 game a second"
                             [2 0]          "0 seconds"}]
    (is (= text (r/pace games ms)))))

;; ======= Games without a winner ==============

(deftest an-even-share-is-of-the-games-with-a-winner
  (is (= 25 (r/even-share ps tied)))
  (is (= 20 (r/even-share ps rs)))
  (is (= 0 (r/even-share ps none) (r/even-share ps []))))

(deftest a-typical-game-is-one-of-all-games
  (let [turns (fn [winner n] (game {:winner winner :turn-count n :hit-failsafe (nil? winner)}))]
    (is (= 773 (:typical-turns (r/stats [(turns "l" 403) (turns nil 773) (turns nil 810)] 1000))))))

(deftest why-games-had-no-winner
  (let [too-long (game {:hit-failsafe true})
        broken   (game {:had-exception true :exception-message "boom"})
        won      (game {:winner "l"})]
    (doseq [[results text]
            [[tied nil]
             [[] nil]
             [(concat (repeat 13 too-long) (repeat 12 won))
              "13 of the 25 games had no winner. They went on too long and were stopped."]
             [[won too-long] "1 of the 2 games had no winner. It went on too long and was stopped."]
             [[too-long] "The game had no winner. It went on too long and was stopped."]
             [[too-long too-long] "None of the 2 games had a winner. They went on too long and were stopped."]
             [[won broken] "1 of the 2 games had no winner. It was ended by an error."]
             [[won broken broken] "2 of the 3 games had no winner. They were ended by errors."]
             [[won broken too-long] "2 of the 3 games had no winner. They went on too long or were ended by an error."]
             [(concat (repeat 1200 too-long) [won])
              "1,200 of the 1,201 games had no winner. They went on too long and were stopped."]]]
      (is (= text (r/without-winner results))))))

(deftest how-the-labs-player-did
  (let [players  (assoc-in ps [0 :strategy] :custom)
        your     (fn [won lost & [unwon]]
                   (r/your-player players (map #(game {:winner %})
                                               (concat (repeat won "l") (repeat lost "m") (repeat (or unwon 0) nil)))))]
    (is (= {:headline "Your player won 20% of the games"
            :verdict  "An even share or a bit better"
            :rows     [["Wins" "20 of 100 (20%)"]
                       ["An even share" "20%"]
                       ["Compared with that" "1.00x"]]}
           (your 20 60 20)))
    (doseq [[won verdict] [[30 "Much better than an even share"]
                           [29 "An even share or a bit better"]
                           [25 "An even share or a bit better"]
                           [24 "Close to an even share, but not better"]
                           [20 "Close to an even share, but not better"]
                           [19 "Worse than an even share"]]]
      (is (= verdict (:verdict (your won (- 100 won)))) won))
    (testing "without a winner there's nothing to compare"
      (is (= {:headline "Your player won 0% of the games" :verdict nil :rows [["Wins" "0 of 2 (0%)"]]}
             (your 0 0 2))))))

(deftest report-of-real-games
  (let [results @real-games
        report  (r/report (r/stats results 2000) results ps)]
    (is (every? string? (mapcat (comp flatten :rows) report)))
    (is (not-any? #(re-find #"NaN|Infinity|null|undefined|:" (str/replace % "Example:" ""))
                  (mapcat (comp flatten :rows) report)))
    (is (= 100 (reduce + (map :rate (r/player-results ps results)))))
    (is (= 100 (reduce + (map :rate (r/turn-order results)))))))
