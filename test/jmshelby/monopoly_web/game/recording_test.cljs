(ns jmshelby.monopoly-web.game.recording-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.edn :as edn]
   [clojure.string :as str]
   [jmshelby.monopoly.core :as core]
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

(defn- record-with-steps
  "A recording, plus how the engine left the players, and every change of
  who owns full groups: [transactions before the step, transactions after
  it, newly full groups]."
  [seed]
  (let [advance core/advance-board
        steps   (atom [])
        end     (atom nil)]
    (with-redefs [core/advance-board
                  (fn [before]
                    (let [after (advance before)
                          new   (reduce disj (full-groups after) (full-groups before))]
                      (when (seq new)
                        (swap! steps conj [(count (:transactions before)) (count (:transactions after)) new]))
                      (reset! end (mapv #(select-keys % [:status :cash]) (:players after)))
                      after))]
      {:recording (rec/record ps seed)
       :steps     @steps
       :end       @end})))

(def games
  "Twenty recorded games, shared by the tests that need many."
  (delay (mapv record-with-steps (range 1 21))))

(defn- winning-game []
  (:recording (nth @games (dec won))))

(defn- engine-game [max-steps]
  (core/rand-game-end-state (mapv #(play/spec % nil) ps) max-steps {:seed won}))

(def ^:private winning-game-in-engine
  (delay (engine-game 1500)))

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
    (is (= r (edn/read-string (pr-str r))))
    (is (< (count (pr-str r)) 200000))))

(deftest every-recording-can-be-sent-as-text
  (doseq [{r :recording} @games]
    (is (= r (edn/read-string (pr-str r))))))

(deftest same-game-as-the-engine
  (let [r        (winning-game)
        again    @winning-game-in-engine
        numbered (map-indexed (fn [i tx] [(inc i) tx]) (:transactions again))
        end      (last (:frames r))]
    (is (= (count (:transactions again)) (:tx end)))
    (testing "moves"
      (is (= (for [[n {:keys [type after-cell]}] numbered :when (= :move type)] [n after-cell])
             (:moves r))))
    (testing "one frame for each roll"
      (is (= (count (filter #(= :roll (:type (second %))) numbered))
             (count (:frames r)))))
    (testing "the last frame is how the game ended"
      (is (= (map :cell-residency (:players again)) (:cells end)))
      (is (= (for [{:keys [status cash]} (:players again)] (if (= :playing status) cash 0))
             (:cash end)))
      (is (= (into {}
                   (for [[seat {:keys [properties]}] (map-indexed vector (:players again))
                         [property {:keys [house-count]}] properties]
                     [property {:player seat :houses house-count}]))
             (:owners end)))
      (is (some #(pos? (:houses %)) (vals (:owners end)))))))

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
    (is (not-any? #(= seat (:player %)) (mapcat (comp vals :owners) since)))))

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
      (is (= [{:tx 0 :cells [0 0 0 0] :worth [1500 1500 1500 1500] :cash [1500 1500 1500 1500] :owners {}}]
             (:frames r)))
      (is (= [] (:log r) (:moves r)))
      (is (= r (edn/read-string (pr-str r))))))
  (with-redefs [core/advance-board (fn [state]
                                     (-> (assoc state :status :complete)
                                         (update :players (partial mapv #(assoc % :status :bankrupt)))))]
    (is (= {:status :error :winner nil :message "Everyone went bankrupt"} (:outcome (rec/record ps won))))))

(defn- rows [recording title]
  (into {} (:rows (first (filter #(= title (:title %)) (:numbers recording))))))

(deftest numbers-cover-the-whole-game
  (let [r            (winning-game)
        txs          (:transactions @winning-game-in-engine)
        how-many     (fn [& kinds] (str (count (filter #(some #{((juxt :type :status :building-type) %)} kinds) txs))))
        total        (fn [f] (labels/money (reduce + (map :amount (filter #(and (= :payment (:type %)) (f %)) txs)))))
        bankruptcies (filter #(= :bankruptcy (:type %)) txs)
        winner       (get-in r [:outcome :winner])
        end          (last (:frames r))
        seat         (.indexOf (map :id ps) winner)]
    (is (= {"Turns" (how-many [:roll nil nil])
            "Rolls, payments, trades and other events" (str (count txs))}
           (rows r "The game")))
    (is (= (into {} (for [{:keys [id name]} ps]
                      [name (if (= id winner)
                              (str "Won, with " (labels/money ((:cash end) seat)) " in cash, "
                                   (count (:owners end)) " properties and a net worth of "
                                   (labels/money ((:worth end) seat)))
                              "Bankrupt")]))
           (rows r "Players")))
    (is (= {"Cash of players still in"            (labels/money ((:cash end) seat))
            "Properties owned"                    (str (count (:owners end)) " of 28")
            "Taxes, cards and fees to the bank"   (total #(= :bank (:to %)))
            "From the bank"                       (total #(= :bank (:from %)))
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
