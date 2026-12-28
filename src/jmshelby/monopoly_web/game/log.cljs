(ns jmshelby.monopoly-web.game.log
  "The readable log of a game, and its big moments. It starts from the
  log the engine prints, and rewrites the entries that are wrong,
  misleading or raw data there."
  (:require
   [clojure.string :as str]
   [clojure.walk :as walk]
   [jmshelby.monopoly.analysis :as analysis]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly.util :as util]
   [jmshelby.monopoly-web.labels :as labels :refer [counted join-names money]]))

(def ^:private big-rent 300)

;; ======= Names ===============================

;; The engine calls players "A" to "F". While the log is being written each
;; player is a single private-use character instead, which nothing else in the
;; text contains. Real names go in last, so nothing can change them.

(defn- marks [players]
  (map #(js/String.fromCharCode (+ 0xE000 %)) (range (count players))))

(defn- put-names-in [text mark->name]
  (str/replace text #"[\uE000-\uF8FF]" #(mark->name %)))

;; ======= The engine's log ====================

(defn- engine-lines
  "The number of each entry's first transaction, and its text."
  [state]
  (for [line (str/split-lines (with-out-str (analysis/print-transaction-log state)))
        :let [[_ start text] (re-find #"^\[ *(\d+)\] (.*)$" line)]
        :when start]
    [(js/parseInt start 10) text]))

(defn- tidy [text]
  (-> text
      (str/replace #"^\*|\*$" "")
      (str/replace #" - MONOPOLY FORMED \(.*\)$" "")
      (str/replace #"(proposes|accepts|declines) trade" "$1 a trade")
      (str/replace "draws card:" "draws a card:")
      (str/replace "uses Get Out" "uses a Get Out")
      (str/replace "tax to bank" "tax to the bank")
      (str/replace #"\$\d+" #(money (js/parseInt (subs % 1) 10)))
      labels/fix-names))

;; ======= Entries the engine gets wrong =======

;; Workaround for a core issue: the log misses many monopolies, and tidy drops
;; the ones it has. Entries say who completes a group from the monopolies they
;; are given: completed is a map of player to groups.
;; https://github.com/jmshelby/monopoly/issues/45

(defn- groups-text [groups]
  (str "the " (join-names (map labels/group-label groups)) (if (next groups) " groups" " group")))

(defn- and-completes [groups]
  (when groups
    (str " and completes " (groups-text groups))))

(defn- trade-text [{:keys [from to]} completed]
  (case (mapv #(contains? completed %) [from to])
    [true true]  (str from " completes " (groups-text (completed from)) " and "
                      to " completes " (groups-text (completed to)) " in a trade")
    [true false] (str from " completes " (groups-text (completed from)) " in a trade with " to)
    [false true] (str to " completes " (groups-text (completed to)) " in a trade with " from)
    nil))

(defn- bankruptcy-text
  [{:keys [player to cash cash-from-assets properties] :or {cash-from-assets 0}} completed]
  (let [cash (+ cash cash-from-assets)
        gets (cond-> []
               (pos? cash)      (conj (money cash))
               (seq properties) (conj (counted (count properties) "property" "properties")))]
    (str player " goes bankrupt to "
         (cond
           (= :bank to)             "the bank"
           (contains? completed to) (str to ", who completes " (groups-text (completed to)))
           (seq gets)               (str to ", who gets " (join-names gets))
           :else                    to))))

;; Workaround for a core issue: a repair card is two payments, for houses and
;; for hotels, and the log shows only the first.
;; https://github.com/jmshelby/monopoly/issues/46

(defn- card-payment-text [txs]
  (let [{:keys [from to]} (first txs)
        amount    (reduce + (map :amount txs))
        repairing (keep #({:house/count "houses" :hotel/count "hotels"}
                          (get-in % [:card :card.cash/multiplier]))
                        txs)]
    (cond
      (= :bank from)     (str to " collects " (money amount) " from the bank")
      (empty? repairing) (str from " pays " (money amount) " to the bank")
      (zero? amount)     (str from " has no " (str/join " or " repairing) " to pay for")
      :else              (str from " pays " (money amount) " to the bank (card)"))))

;; Workaround for a core issue: when the houses on a repair card bankrupt a
;; player, the engine still records their payment for the hotels, of $0.

(defn- without-payments-when-out [lines transactions]
  (let [out-since (into {} (keep-indexed (fn [i {:keys [type player]}]
                                           (when (= :bankruptcy type) [player (inc i)])))
                        transactions)]
    (remove (fn [[start]]
              (let [{:keys [type from]} (nth transactions (dec start))]
                (and (= :payment type) (< (out-since from start) start))))
            lines)))

;; Workaround for a core issue: many other entries are raw data, or misleading.
;; https://github.com/jmshelby/monopoly/issues/47

(defn- roll-text [[{:keys [player roll]} {:keys [after-cell cause]} sent-to-jail]]
  (let [total  (reduce + roll)
        square (when after-cell (labels/square-label after-cell))]
    (cond
      (nil? square)               (str player " rolls " (first roll) " and " (second roll) " in jail, no double")
      (= [:roll :double 3] cause) (str player " rolls a third double and goes to jail")
      sent-to-jail                (str player " rolls " total ", lands on " square " and is sent to jail")
      :else                       (str player " rolls " total " and moves to " square
                                       (when (= "Jail" square) ", just visiting")
                                       (when (apply = roll) " (rolled double)")))))

(defn- move-text [{:keys [player driver before-cell after-cell]}]
  (if (= :incarceration driver)
    (str player " goes to jail")
    (str player " moves from " (labels/square-label before-cell) " to " (labels/square-label after-cell))))

(defn- property-group [property]
  (:group-name (get (util/board-prop->def defs/board) property)))

(defn- buildings-text
  "\"a house on Baltic Ave\", or how many on each color group."
  [[{:keys [building-type property]} & more :as txs]]
  (if more
    (join-names
     (for [group (distinct (map (comp property-group :property) txs))
           :let [on-group (filter #(= group (property-group (:property %))) txs)
                 {:keys [house hotel]} (frequencies (map :building-type on-group))]]
       (str (join-names (cond-> []
                          house (conj (counted house "house"))
                          hotel (conj (counted hotel "hotel"))))
            " on " (groups-text [group]))))
    (str "a " (name building-type) " on " (labels/property-label property))))

(defn- lifted-mortgages-text [txs]
  (str (if (next txs) "mortgages on " "mortgage on ")
       (join-names (map (comp labels/property-label :property) txs))))

(defn- acquisition-text [{:keys [to-player from-player property acquisition-style mortgage-final-fee]}]
  (str to-player " gets " (labels/property-label property) " from " from-player
       (if (= [:mortgaged :pay-mortgage] acquisition-style)
         (str " and pays " (money mortgage-final-fee) " to lift its mortgage")
         (str ", still mortgaged, and pays " (money mortgage-final-fee) " interest"))))

(defn- total [k txs]
  (money (reduce + (map k txs))))

(defn- rewritten
  "The text of an entry, from the transactions it covers, or nil if the
  engine's own will do."
  [[{:keys [type player property] :as tx} :as txs] completed]
  (let [property (when property (labels/property-label property))]
    (case type
      :roll                (roll-text txs)
      :move                (move-text tx)
      :purchase            (str player " buys " property " for " (money (:price tx))
                                (and-completes (completed player)))
      :purchase-house      (str player " builds " (buildings-text txs) " for " (total :price txs))
      :sell-house          (str player " sells " (buildings-text txs) " for " (total :proceeds txs))
      :liquidate-assets    (str player " sells all houses and hotels for " (money (:proceeds tx)))
      :payment             (case (:reason tx)
                             :card      (card-payment-text txs)
                             :allowance (str (:to tx) " collects " (money (:amount tx)) " for passing Go")
                             nil)
      :unmortgage-property (str player " lifts the " (lifted-mortgages-text txs) " for " (total :cost txs))
      :acquisition         (acquisition-text tx)
      :bail                (let [[means _ roll] (:means tx)]
                             (when (= :roll means)
                               (str player " gets out of jail with a double " (first roll))))
      :trade               (trade-text tx completed)
      :bankruptcy          (bankruptcy-text tx completed)
      ;; Workaround for a core issue: after a bankruptcy this can name the wrong player,
      ;; so nobody is named.
      :auction-initiated   (if-let [declined-by (:declined-by tx)]
                             (str declined-by " doesn't buy " property ", so it goes to auction")
                             (str "The bank puts " property " up for auction"))
      :auction-completed   (str (:winner tx) " wins " property " for " (money (:winning-bid tx)) " at auction"
                                (and-completes (completed (:winner tx))))
      :auction-passed      (str "Nobody bids for " property ", so the bank keeps it")
      nil)))

;; ======= The log =============================

(defn- moment [{:keys [type reason amount]} completed]
  (cond
    (= :bankruptcy type)                        :bankruptcy
    (seq completed)                             :monopoly
    (and (= :rent reason) (<= big-rent amount)) :rent))

(defn entries
  "The log of a game, from its final state. players are in playing order.
  monopolies are the color groups completed during the game, each with the
  number of the transaction that did it. An entry's :tx is the last
  transaction it covers, counting from 1."
  [{:keys [players] :as state} named-players monopolies]
  (let [marks        (marks players)
        id->mark     (zipmap (map :id named-players) marks)
        mark->name   (zipmap marks (map :name named-players))
        state        (walk/postwalk-replace (zipmap (map :id players) marks) state)
        transactions (:transactions state)
        lines        (without-payments-when-out (engine-lines state) transactions)
        ends         (concat (map (comp dec first) (rest lines)) [(count transactions)])]
    (mapv (fn [[start text] end]
            (let [txs       (subvec transactions (dec start) end)
                  completed (->> monopolies
                                 (filter #(<= start (:tx %) end))
                                 (group-by (comp id->mark :player)))
                  completed (update-vals completed #(map :group %))]
              {:tx     end
               :text   (put-names-in (or (rewritten txs completed) (tidy text)) mark->name)
               :moment (moment (first txs) completed)}))
          lines ends)))
