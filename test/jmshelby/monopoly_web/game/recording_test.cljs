(ns jmshelby.monopoly-web.game.recording-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.edn :as edn]
   [clojure.string :as str]
   [jmshelby.monopoly.core :as core]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly.util :as util]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.game.recording :as rec]
   [jmshelby.monopoly-web.labels :as labels]
   [jmshelby.monopoly-web.strategies :as strategies]))

(def ps
  (mapv (fn [name color strategy]
          {:id (str name "-id") :name name :color color :strategy strategy :settings {}})
        ["Leo" "Maya" "Nina" "Omar"]
        (range)
        [:shark :shark :steady :impulsive]))

(def won
  "A game with a winner, bankruptcies, rents of $300 or more, and
  monopolies completed by a trade and by a bankruptcy."
  6)

(defn- full-groups
  "The color groups with a single owner, as #{[seat group]}, by the engine's reckoning."
  [state]
  (->> (vals (util/owned-property-details state))
       (filter :group-monopoly?)
       (map (juxt :owner (comp :group-name :def)))
       set))

(defn- owned-in-engine
  "What a recording should show of who owns what, from the engine's state."
  [{:keys [players]}]
  (into {}
        (for [[seat {:keys [properties]}] (map-indexed vector players)
              [property {:keys [house-count status]}] properties]
          [property (cond-> {:player seat :houses house-count}
                      (= :mortgaged status) (assoc :mortgaged true))])))

(defn- owners
  "Who owns what in a frame of a recording."
  [recording frame]
  (nth (:boards recording) (:owners frame)))

(defn- bankrupt-in-engine
  "The seats that are out of the game, from the engine's state."
  [{:keys [players]}]
  (set (keep-indexed (fn [seat {:keys [status]}] (when (= :bankrupt status) seat)) players)))

(defn- jailed-in-engine
  "The seats that are in jail and not only visiting, from the engine's state."
  [{:keys [players]}]
  (set (keep-indexed (fn [seat {:keys [status jail-spell]}] (when (and jail-spell (= :playing status)) seat)) players)))

(defn- acts-in-engine
  "Which seat did something in a step of the engine, and whether that was a
  roll of the dice. Nil if nothing happened."
  [before after]
  (let [new (drop (count (:transactions before)) (:transactions after))]
    (when (seq new)
      {:tx     (count (:transactions after))
       :player (.indexOf (map :id (:players before)) (get-in before [:current-turn :player]))
       :roll?  (boolean (some #(= :roll (:type %)) new))})))

(defn- rent-in-engine
  "The rent that bankrupted a player in a step of the engine, as [bankrupt
  owner square amount], if they got there with their own roll."
  [before after]
  (let [new                    (drop (count (:transactions before)) (:transactions after))
        one                    (fn [type] (first (filter #(= type (:type %)) new)))
        {:keys [player to]}    (one :bankruptcy)
        {:keys [after-cell]}   (one :move)]
    (when (and player (not= :bank to) after-cell (not (one :card-draw)))
      (let [[owner amount] (util/rent-owed? (-> before
                                                (assoc-in [:players (.indexOf (map :id (:players before)) player) :cell-residency] after-cell)
                                                (assoc-in [:current-turn :dice-rolls] [(:roll (one :roll))])))]
        [player owner after-cell amount]))))

(defn- record-with-steps
  "A recording, plus how the engine left the players, who owned what, who was
  out and who was in jail after each number of transactions, who did something in each
  step, the rents that bankrupted someone, and every change of who owns full groups:
  [transactions before the step, transactions after it, newly full groups]."
  [seed]
  (let [advance core/advance-board
        steps   (atom [])
        full    (atom #{})
        owned   (atom {})
        out     (atom {})
        jailed  (atom {})
        acts    (atom [])
        rents   (atom [])
        end     (atom nil)]
    (with-redefs [core/advance-board
                  (fn [before]
                    (let [after (advance before)]
                      (when (not= (map :properties (:players before)) (map :properties (:players after)))
                        (let [now-full (full-groups after)
                              new      (reduce disj now-full @full)]
                          (when (seq new)
                            (swap! steps conj [(count (:transactions before)) (count (:transactions after)) new]))
                          (reset! full now-full)))
                      (swap! owned assoc (count (:transactions after)) (owned-in-engine after))
                      (swap! out assoc (count (:transactions after)) (bankrupt-in-engine after))
                      (swap! jailed assoc (count (:transactions after)) (jailed-in-engine after))
                      (some->> (acts-in-engine before after) (swap! acts conj))
                      (some->> (rent-in-engine before after) (swap! rents conj))
                      (reset! end (mapv #(select-keys % [:status :cash]) (:players after)))
                      after))]
      {:recording (rec/record ps seed)
       :steps     @steps
       :owned     @owned
       :out       @out
       :jailed    @jailed
       :acts      @acts
       :rents     @rents
       :end       @end})))

(def games
  "Twenty recorded games, shared by the tests that need many."
  (delay (mapv record-with-steps (range 1 21))))

(defn- rows [recording title]
  (into {} (:rows (first (filter #(= title (:title %)) (:numbers recording))))))

(defn- winning-game []
  (:recording (nth @games (dec won))))

(defn- engine-game [max-steps]
  (core/rand-game-end-state (mapv #(play/spec % nil) ps) max-steps {:seed won}))

(def ^:private winning-game-in-engine
  (delay (engine-game 1500)))

(def ^:private longest-game
  "Railroad Barons rarely bankrupt each other, so they reach the step limit."
  (delay (rec/record (mapv #(assoc % :strategy :railroad-baron) ps) 1)))

(deftest a-finished-game
  (let [r (rec/record ps won) end (last (:frames r))]
    (is (= won (:seed r)))
    (is (= :won (get-in r [:outcome :status])))
    (is (nil? (get-in r [:outcome :message])))
    (is (= 1 (count (filter pos? (:worth end)))))
    (is (= (get-in r [:outcome :winner])
           (:id (nth ps (first (keep-indexed (fn [i w] (when (pos? w) i)) (:worth end)))))))
    (is (= ps (:players r)))
    (is (apply < (map :tx (:frames r))))
    (is (= r (winning-game)))
    (is (= r (edn/read-string (pr-str r))))))

(deftest every-recording-can-be-sent-as-text
  (doseq [r (cons @longest-game (map :recording @games))]
    (is (= r (edn/read-string (pr-str r))))))

(deftest recordings-are-small-enough-for-a-phone
  (is (< (count (pr-str (winning-game))) 100000))
  (is (= :limit (get-in @longest-game [:outcome :status])))
  (is (< (count (pr-str @longest-game)) 350000)))

(deftest every-frame-shows-who-owns-what
  (doseq [{:keys [recording owned]} @games
          {:keys [tx] :as frame}    (:frames recording)]
    (is (= (owned tx) (owners recording frame))))
  (testing "each board is stored once, in the order they appear"
    (doseq [{:keys [boards frames]} (cons @longest-game (map :recording @games))]
      (is (apply distinct? boards))
      (is (= (range (count boards)) (distinct (map :owners frames)))))))

(deftest every-frame-says-who-is-out
  (doseq [{:keys [recording out]} @games
          {:keys [tx] :as frame}  (:frames recording)]
    (is (= (out tx) (:out frame))))
  (testing "one more at a time, until only the winner is left"
    (let [{:keys [frames outcome]} (winning-game)
          outs                     (distinct (map :out frames))]
      (is (= #{} (first outs)))
      (is (apply < (map count outs)))
      (is (= (set (keep-indexed (fn [seat {:keys [id]}] (when (not= id (:winner outcome)) seat)) ps))
             (last outs))))))

(deftest every-frame-says-who-is-in-jail
  (doseq [{:keys [recording jailed]} @games
          {:keys [tx jail]}          (:frames recording)]
    (is (= (jailed tx) jail)))
  (is (some (fn [{:keys [cells jail out]}]
              (some #(and (= 10 (cells %)) (not (jail %)) (not (out %))) (range 4)))
            (mapcat (comp :frames :recording) @games))
      "someone who's only visiting"))

(deftest a-turn-belongs-to-the-player-who-has-it
  (doseq [{:keys [recording acts]} @games
          :let [frames (:frames recording)
                turns  (group-by #(rec/frame-at-tx frames (:tx %)) acts)]]
    (is (= (count frames) (count turns)))
    (doseq [[index {:keys [player]}] (map-indexed vector frames)
            :let [acts (turns index)]]
      (is (= #{player} (set (map :player acts))) "nobody else does anything in it")
      (is (<= (count (filter :roll? acts)) 1) "after a double, the next roll is another turn")
      (testing "it goes on until the next roll, so what a player does before that is still part of it"
        (when (and (pos? index) (= player (:player (nth frames (dec index)))))
          (is (:roll? (first acts))))))))

(deftest the-most-important-thing-in-a-turn
  (let [{:keys [log frames]} (winning-game)
        headlines            (map #(nth log (:headline %)) frames)]
    (is (= (range (count frames)) (map :frame headlines)))
    (doseq [[frame entries] (group-by :frame log)
            :let [{:keys [moment text]} (nth headlines frame)
                  moments (set (keep :moment entries))
                  any?    (fn [pattern] (some #(re-find pattern (:text %)) entries))]]
      (is (= (some moments [:bankruptcy :monopoly :rent]) moment))
      (when-not moment
        (cond
          (any? #" builds ")        (is (str/includes? text " builds "))
          (any? #" (buys|wins) ")   (is (re-find #" (buys|wins) " text))
          (any? #" accepts ")       (is (str/includes? text " accepts "))
          (any? #" rent to ")       (is (str/includes? text " rent to "))
          :else                     (is (not (re-find #" (offers|declines) " text))))))))

(deftest nobody-stays-on-go-to-jail
  (is (not-any? #{30} (mapcat :cells (mapcat (comp :frames :recording) @games)))))

(deftest same-game-as-the-engine
  (let [r        (winning-game)
        again    @winning-game-in-engine
        numbered (map-indexed (fn [i tx] [(inc i) tx]) (:transactions again))
        end      (last (:frames r))]
    (is (= (count (:transactions again)) (:tx end)))
    (testing "moves"
      (is (= (for [[n {:keys [type after-cell]}] numbered :when (= :move type)] [n after-cell])
             (:moves r))))
    (testing "one frame for each roll, as nobody in this game goes bankrupt over bail"
      (is (= (count (filter #(= :roll (:type (second %))) numbered))
             (count (:frames r)))))
    (testing "the last frame is how the game ended"
      (is (= (map :cell-residency (:players again)) (:cells end)))
      (is (= (for [{:keys [status cash]} (:players again)] (if (= :playing status) cash 0))
             (:cash end)))
      (is (= (owned-in-engine again) (owners r end)))
      (is (some #(pos? (:houses %)) (vals (owners r end)))))))

(deftest nothing-left-once-bankrupt
  (is (some (fn [{:keys [status cash]}] (and (= :bankrupt status) (pos? cash)))
            (mapcat :end @games))
      "a game where the engine leaves a bankrupt player some cash")
  (doseq [{:keys [recording end]} @games
          [seat {:keys [status]}] (map-indexed vector end)
          :when (= :bankrupt status)
          :let [{:keys [log frames]} recording
                bankruptcy (first (filter #(and (= :bankruptcy (:moment %))
                                                (str/starts-with? (:text %) (:name (ps seat))))
                                          log))
                since      (drop (:frame bankruptcy) frames)]]
    (is (seq since))
    (is (every? #(= [0 0] [((:cash %) seat) ((:worth %) seat)]) since))
    (is (not-any? #(= seat (:player %)) (mapcat (comp vals (partial owners recording)) since)))))

(deftest bankruptcies-have-a-reason
  (let [text-of (fn [recording name]
                  (first (filter #(str/starts-with? % name)
                                 (keep #(when (= :bankruptcy (:moment %)) (:text %)) (:log recording)))))
        name-of (fn [seat] (:name (nth ps (.indexOf ["A" "B" "C" "D"] seat))))]
    (is (< 20 (count (mapcat :rents @games))))
    (doseq [{:keys [recording rents]} @games]
      (doseq [[bankrupt owner square amount] rents]
        (is (str/starts-with? (text-of recording (name-of bankrupt))
                              (str (name-of bankrupt) " lands on " (labels/square-label square)
                                   ", can't pay " (labels/money amount) " rent to " (name-of owner)
                                   " and goes bankrupt"))))
      (doseq [{:keys [moment text]} (:log recording)
              :when (= :bankruptcy moment)]
        (is (re-find #"(can't|unable to) pay (the )?\$" text))))))

(deftest log-lines-up-with-the-board
  (let [{:keys [log frames]} (winning-game)]
    (is (= (:tx (last frames)) (:tx (last log))))
    (is (apply < (map :tx log)))
    (is (every? #(= (:frame %) (rec/frame-at-tx frames (:tx %))) log))
    (is (= #{nil :monopoly :bankruptcy :rent} (set (map :moment log))))))

(defn- announced
  "The color groups that a log entry says this player completes."
  [text name]
  (let [[_ groups] (re-find (re-pattern (str name "(?:, who| (?:buys|wins) .* and)? completes the (.*?) groups?\\b"))
                            text)]
    (when groups (str/split groups #", | and "))))

(deftest every-new-monopoly-is-announced
  (let [causes (atom #{})]
    (doseq [{:keys [recording steps]} @games]
      (doseq [[before after new] steps
              [seat group]       new
              :let [{:keys [name]} (nth ps (.indexOf ["A" "B" "C" "D"] seat))
                    entries        (filter #(and (< before (:tx %) (inc after))
                                                 (some #{(labels/group-label group)} (announced (:text %) name)))
                                           (:log recording))]]
        (is (= 1 (count entries)) (str "seed " (:seed recording) ", " name ", " group))
        (is (every? #{:monopoly :bankruptcy} (map :moment entries)))
        (swap! causes conj (re-find #"buys|trade|auction|bankrupt" (:text (first entries)))))
      (testing "and nothing else is"
        (is (= (reduce + (map (comp count last) steps))
               (count (for [{:keys [text]} (:log recording)
                            {:keys [name]} ps
                            group          (announced text name)]
                        group))))))
    (is (= #{"buys" "trade" "auction" "bankrupt"} @causes))))

(deftest the-last-property-completes-the-group
  (let [won-at-auction (fn [seat property bid]
                         {:type :auction-completed :winner seat :property property :winning-bid bid})]
    (with-redefs [core/advance-board
                  (fn [state]
                    (-> state
                        (assoc :status :complete)
                        (assoc-in [:players 0 :properties] {:park-place {:status :paid :house-count 0}
                                                            :boardwalk  {:status :paid :house-count 0}})
                        (assoc-in [:players 1 :properties] {:oriental-ave {:status :paid :house-count 0}})
                        (assoc :transactions [(won-at-auction "A" :park-place 70)
                                              (won-at-auction "A" :boardwalk 90)
                                              (won-at-auction "B" :oriental-ave 60)])))]
      (is (= [["Leo wins Park Place for $70 at auction" nil]
              ["Leo wins Boardwalk for $90 at auction and completes the blue group" :monopoly]
              ["Maya wins Oriental Ave for $60 at auction" nil]]
             (map (juxt :text :moment) (:log (rec/record ps won))))))))

(deftest landings-count-up-to-a-point
  (is (= [2 0 1] (take 3 (rec/landings [[1 0] [3 2] [5 0] [9 1]] 5))))
  (is (= 40 (count (rec/landings [] 0))))
  (is (= [0 0 0] (take 3 (rec/landings [[1 0]] 0))))
  (let [{:keys [moves frames]} (winning-game)
        all (rec/landings moves (:tx (last frames)))]
    (is (= (count moves) (reduce + all)))
    (is (= 40 (count all)))))

(defn- route
  "The route of a turn that starts on one square, and has these moves."
  [from moves & [jailed?]]
  (rec/route {:frames [{:tx 3 :player 1 :cells [0 from] :jail #{}}
                       {:tx 9 :player 0 :cells [(or (peek moves) 0) from] :jail (if jailed? #{0} #{})}]
              ;; The first is from the turn before, and the last from the one after
              :moves  (-> [[3 from]]
                          (into (map-indexed (fn [i cell] [(+ 4 i) cell])) moves)
                          (conj [10 39]))}
             1))

(deftest routes-go-around-the-board
  (testing "through every square"
    (is (= [0 1 2 3 4 5] (route 0 [5]))))
  (testing "in the order of the moves, when a card moves a player on"
    (is (= [0 1 2 3 4 5 6 7 8 9 10 11] (route 0 [7 11]))))
  (testing "backwards for Go Back 3 Spaces"
    (is (= [0 1 2 3 4 5 6 7 6 5 4] (route 0 [7 4]))))
  (testing "but straight to Jail"
    (is (= [0 1 2 10] (route 0 [2 10] true)))
    (is (= [0 10] (route 0 [10] true))))
  (testing "which visitors aren't sent to"
    (is (= [0 1 2 3 4 5 6 7 8 9 10] (route 0 [10]))))
  (testing "nowhere without a move"
    (is (nil? (route 0 [])))
    (is (nil? (rec/route {:frames [{:tx 3 :player 0 :cells [3] :jail #{}}] :moves [[2 3]]} 0)))))

(deftest routes-pass-go
  (is (= [37 38 39 0 1 2]
         (rec/route {:frames [{:tx 1 :player 0 :cells [37] :jail #{}} {:tx 3 :player 0 :cells [2] :jail #{}}]
                     :moves  [[1 37] [3 2]]}
                    1))))

(deftest only-go-back-3-spaces-looks-like-going-back
  (let [cells     (:cells defs/board)
        where     (fn [k v] (first (keep-indexed #(when (= v (k %2)) %1) cells)))
        distances (for [{:keys [deck] [style target] :card.move/cell} (:cards defs/board)
                        :when (#{:type :property} style)
                        [from cell] (map-indexed vector cells)
                        :when (and (= :card (:type cell)) (= deck (:name cell)))]
                    (mod (- (where (if (= :type style) :type :name) target) from) 40))]
    (is (= [[:back 3]] (filter #(= :back (first %)) (keep :card.move/cell (:cards defs/board)))))
    (is (< 15 (count distances)))
    (is (not-any? #{37} distances))))

(deftest routes-of-whole-games
  (let [turns (for [{{:keys [frames moves] :as recording} :recording} @games
                    index (range 1 (count frames))
                    :let [{:keys [player cells jail tx]} (nth frames index)
                          before (nth frames (dec index))
                          route  (rec/route recording index)]]
                {:route route :from (nth (:cells before) player) :to (nth cells player)
                 :jailed? (contains? jail player) :moved? (boolean (some #(< (:tx before) (first %) (inc tx)) moves))})]
    (is (every? #(= (:moved? %) (some? (:route %))) turns))
    (doseq [{:keys [route from to jailed?]} turns
            :when route
            :let [jumps (remove (fn [[a b]] (#{1 39} (mod (- b a) 40))) (partition 2 1 route))]]
      (is (= [from to] [(first route) (peek route)]))
      (is (or (empty? jumps)
              (and jailed? (= 1 (count jumps)) (= (last jumps) (take-last 2 route))))
          (str route)))
    (testing "with some of each kind"
      (is (some #(and (:route %) (:jailed? %)) turns))
      (is (some #(some (fn [[a b]] (= 39 (mod (- b a) 40))) (partition 2 1 (:route %))) turns)))))

(deftest frames-by-transaction
  (let [frames [{:tx 2} {:tx 5} {:tx 9}]]
    (is (= [0 0 1 1 1 2 2] (map #(rec/frame-at-tx frames %) [0 2 3 4 5 6 9])))
    (is (= 2 (rec/frame-at-tx frames 10)))
    (is (= 0 (rec/frame-at-tx [{:tx 0}] 0)))))

(deftest unfinished-games-say-why
  (with-redefs [play/max-steps 20]
    (let [r (rec/record ps won)]
      (is (= {:status :limit :winner nil :message nil} (:outcome r)))
      (is (= (count (:transactions (engine-game 20)))
             (:tx (last (:frames r)))
             (:tx (last (:log r)))))))
  (with-redefs [strategies/decide-fn (fn [& _] (fn [& _] (throw (js/Error. "boom"))))]
    (let [r (rec/record ps won)]
      (is (= {:status :error :winner nil :message "boom"} (:outcome r)))
      (is (= [{:tx 0 :player 0 :cells [0 0 0 0] :worth [1500 1500 1500 1500] :cash [1500 1500 1500 1500]
               :out #{} :jail #{} :owners 0 :headline nil}]
             (:frames r)))
      (is (= [{}] (:boards r)))
      (is (= "1" (get (rows r "The game") "Turns")))
      (is (= [] (:log r) (:moves r)))
      (is (= r (edn/read-string (pr-str r))))))
  (with-redefs [core/advance-board (fn [state]
                                     (-> (assoc state :status :complete)
                                         (update :players (partial mapv #(assoc % :status :bankrupt)))))]
    (is (= {:status :error :winner nil :message "Everyone went bankrupt"} (:outcome (rec/record ps won))))))

(deftest the-last-player-left-at-the-step-limit-wins
  (let [last-step (assoc @winning-game-in-engine :status :playing)
        winner    (get-in (winning-game) [:outcome :winner])]
    (with-redefs [play/max-steps     0
                  core/advance-board (constantly last-step)]
      (is (= {:status :won :winner winner :message nil} (:outcome (rec/record ps won)))))))

(deftest a-game-that-stops-in-the-middle-of-a-turn
  (let [limit 34
        end   (engine-game limit)]
    (is (= :purchase-house (:type (peek (:transactions end)))) "a limit that stops the game while a player builds")
    (with-redefs [play/max-steps limit]
      (let [{:keys [frames log] :as r} (rec/record ps won)
            at-end                     (peek frames)]
        (is (= (count (filter #(= :roll (:type %)) (:transactions end))) (count frames)))
        (is (= (count (:transactions end)) (:tx at-end)))
        (is (= (map :cash (:players end)) (:cash at-end)))
        (is (= (owned-in-engine end) (owners r at-end)))
        (is (str/includes? (:text (peek log)) " builds "))
        (is (= (dec (count frames)) (:frame (peek log))))
        (is (= (str (count frames)) (get (rows r "The game") "Turns")))))))

(deftest reports-every-turn-while-recording
  (let [turns (atom 0)]
    (with-redefs [play/max-steps 60]
      (is (= (rec/record ps won)
             (rec/record ps won #(swap! turns inc)))))
    (is (= (count (filter #(= :roll (:type %)) (:transactions (engine-game 60))))
           @turns))))

(deftest numbers-cover-the-whole-game
  (let [r            (winning-game)
        txs          (:transactions @winning-game-in-engine)
        how-many     (fn [& kinds] (str (count (filter #(some #{((juxt :type :status :building-type) %)} kinds) txs))))
        total        (fn [f] (labels/money (reduce + (map :amount (filter #(and (= :payment (:type %)) (f %)) txs)))))
        bankruptcies (filter #(= :bankruptcy (:type %)) txs)
        winner       (get-in r [:outcome :winner])
        end          (last (:frames r))
        seat         (.indexOf (map :id ps) winner)]
    (is (= {"Turns" (str (count (:frames r)))
            "Rolls, payments, trades and other events" (str (count txs))}
           (rows r "The game")))
    (is (= (into {} (for [{:keys [id name]} ps]
                      [name (if (= id winner)
                              (str "Won, with " (labels/money ((:cash end) seat)) " in cash, "
                                   (count (owners r end)) " properties and a net worth of "
                                   (labels/money ((:worth end) seat)))
                              "Bankrupt")]))
           (rows r "Players")))
    (is (= {"Cash of players still in"            (labels/money ((:cash end) seat))
            "Properties owned"                    (str (count (owners r end)) " of 28")
            "Taxes and card payments to the bank" (total #(= :bank (:to %)))
            "Collected at Go and from cards"      (total #(= :bank (:from %)))
            "Rent paid"                           (total #(= :rent (:reason %)))
            "Houses built"                        (how-many [:purchase-house nil :house])
            "Hotels built"                        (how-many [:purchase-house nil :hotel])}
           (rows r "Money and property")))
    (is (= {"Trades made"                (how-many [:trade :accept nil])
            "Trades declined"            (how-many [:trade :decline nil])
            "Auctions started"           (how-many [:auction-initiated nil nil])
            "Properties sold at auction" (how-many [:auction-completed nil nil])
            "Auctions with no bids"      (how-many [:auction-passed nil nil])}
           (rows r "Trades and auctions")))
    (is (= (for [{:keys [player to properties]} bankruptcies]
             [(:name (ps (.indexOf ["A" "B" "C" "D"] player)))
              (str "To " (:name (ps (.indexOf ["A" "B" "C" "D"] to))) ", with "
                   (count properties) " properties")])
           (:rows (last (:numbers r)))))))

(deftest numbers-of-an-unfinished-game
  (with-redefs [play/max-steps 20]
    (let [r (rec/record ps won)]
      (is (every? #(str/starts-with? % "Still in, with $") (vals (rows r "Players"))))
      (is (not-any? #(= "Bankruptcies" (:title %)) (:numbers r))))))

(deftest reading-a-recording-at-a-frame
  (let [{:keys [frames log] :as recording} (winning-game)]
    (doseq [index [0 40 (dec (count frames))]
            :let [frame   (rec/board-at recording index)
                  entries (rec/entries-by log index)]]
      (is (= (owners recording (nth frames index)) (:owners frame)))
      (is (= (dissoc (nth frames index) :owners) (dissoc frame :owners)))
      (testing "with the log entries that have happened, and no others"
        (is (= (subvec log 0 entries)
               (filter #(<= (:tx %) (:tx frame)) log)))))
    (is (= 0 (rec/entries-by [] 5)))))
