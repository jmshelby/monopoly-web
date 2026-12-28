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

(defn- a-or-number [n word]
  (if (= 1 n) (str "a " word) (counted n word)))

(defn- side-text
  "What one side of a trade holds."
  [{:keys [cash properties cards]}]
  (let [in-board-order (filter (set properties) (map :name (:cells defs/board)))
        items          (cond-> (mapv labels/property-label in-board-order)
                         (pos? (or cash 0)) (->> (cons (money cash)))
                         (seq cards)        (concat [(a-or-number (count cards) "Get Out of Jail Free card")]))]
    (if (seq items) (join-names items) "nothing")))

(defn- trade-text [{:keys [from to status asking offering]} completed]
  (let [given  (side-text offering)
        wanted (side-text asking)
        offer  (str given " for " wanted)
        full   (fn [player] (str player " completes " (groups-text (completed player))))]
    (case (mapv #(contains? completed %) [from to])
      [true true]  (str (full from) " and " (full to) " in a trade where " to " gets " offer)
      [true false] (str (full from) " in a trade with " to ", who gets " offer)
      [false true] (str (full to) " in a trade with " from ", who gets " wanted " for " given)
      (case status
        ;; An amount right after an Arabic or Hebrew name would show before it
        :proposal (str from " offers " given " to " to " for " wanted)
        :accept   (str to " accepts " from "'s offer of " offer)
        :decline  (str to " declines " from "'s offer of " offer)))))

;; Workaround for a core issue: a repair card is two payments, for houses and
;; for hotels, and the log shows only the first.
;; https://github.com/jmshelby/monopoly/issues/46

;; Workaround for a core issue: when a card has a player pay or collect from all
;; the others, only the bank pays or collects. The text says so, or it wouldn't
;; fit the card's.
;; https://github.com/jmshelby/monopoly/issues/62

(defn- card-payment-text [txs]
  (let [{:keys [from to card]} (first txs)
        amount       (reduce + (map :amount txs))
        repairing    (keep #({:house/count "houses" :hotel/count "hotels"}
                             (get-in % [:card :card.cash/multiplier]))
                           txs)
        for-everyone (when (= :player/count (:card.cash/multiplier card))
                       ", which settles it for everyone")]
    (cond
      (= :bank from) (str to " collects " (money amount) " from the bank" for-everyone)
      (zero? amount) (str from " has no " (str/join " or " repairing) " to pay for")
      :else          (str from " pays " (money amount) " to the bank" for-everyone))))

;; Workaround for a core issue: when the houses on a repair card bankrupt a
;; player, the engine still records their payment for the hotels, of $0.
;; https://github.com/jmshelby/monopoly/issues/57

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

(defn- hotel? [{:keys [building-type]}]
  (= :hotel building-type))

(defn- buildings-text
  "\"a house on Baltic Ave\", or how many on each color group. A hotel
  replaces 4 houses, and is sold back to 4 houses, so houses bought or sold
  along with a hotel on the same property aren't mentioned."
  [txs]
  (join-names
   (for [group (distinct (map (comp property-group :property) txs))
         :let [on-group   (filter #(= group (property-group (:property %))) txs)
               properties (distinct (map :property on-group))
               hotels     (set (map :property (filter hotel? on-group)))
               houses     (remove (comp hotels :property) on-group)]]
     (str (join-names (cond-> []
                        (seq houses) (conj (a-or-number (count houses) "house"))
                        (seq hotels) (conj (a-or-number (count hotels) "hotel"))))
          " on " (if (next properties)
                   (groups-text [group])
                   (labels/property-label (first properties)))))))

(defn- houses-left-text
  "What a sale leaves where there were hotels."
  [txs]
  (let [hotels (set (map :property (filter hotel? txs)))
        sold   (count (filter (comp hotels :property) txs))
        left   (- (* 5 (count hotels)) sold)]
    (when (pos? left)
      (str ", leaving " (a-or-number left "house") " where the " (if (next hotels) "hotels were" "hotel was")))))

(defn- lifted-mortgages-text [txs]
  (str (if (next txs) "mortgages on " "mortgage on ")
       (join-names (map (comp labels/property-label :property) txs))))

(defn- left-mortgaged?
  "Whether a property is mortgaged after these transactions, latest first.
  owner is who has it by then."
  [property owner txs]
  (let [[{:keys [type player to-player acquisition-style]} previous] (filter #(= property (:property %)) txs)]
    (case type
      ;; Workaround for a core issue: a property that a player mortgages while they're
      ;; trading it away arrives without the mortgage.
      ;; https://github.com/jmshelby/monopoly/issues/61
      :mortgage-property (= owner player)
      :acquisition       (or (= [:mortgaged :pay-interest] acquisition-style)
                             (= [:mortgage-property to-player] ((juxt :type :player) previous)))
      false)))

(defn- acquisition-text
  [{:keys [to-player from-player property acquisition-style mortgage-final-fee] :as tx} earlier]
  (let [fee (money mortgage-final-fee)]
    (str to-player " gets " (labels/property-label property) " from " from-player
         (cond
           (= [:mortgaged :pay-interest] acquisition-style)
           (str ", still mortgaged, and pays " fee " interest")
           ;; Workaround for a core issue: a player can raise the money to lift a mortgage by
           ;; mortgaging the same property, which then stays mortgaged.
           ;; https://github.com/jmshelby/monopoly/issues/58
           (left-mortgaged? property to-player (cons tx earlier))
           (str " and pays " fee " to the bank. It stays mortgaged, because " to-player
                " mortgaged it again to raise the money")
           :else
           (str " and pays " fee " to lift its mortgage")))))

;; ======= Bankruptcies ========================

(defn received
  "The properties that a transaction gave to a player."
  [{:keys [type] :as tx} player]
  (case type
    :purchase          (when (= player (:player tx)) [(:property tx)])
    :auction-completed (when (= player (:winner tx)) [(:property tx)])
    :bankruptcy        (when (= player (:to tx)) (keys (:properties tx)))
    :trade             (when (= :accept (:status tx))
                         (concat (when (= player (:from tx)) (:properties (:asking tx)))
                                 (when (= player (:to tx)) (:properties (:offering tx)))))
    nil))

(defn- settling?
  "Whether this transaction can come between a player being given mortgaged
  properties and paying for them. In a trade, the other player may have to
  pay first and go bankrupt, and then the bank auctions what they had."
  [{:keys [type to]}]
  (case type
    (:acquisition :mortgage-property :sell-house)           true
    (:auction-initiated :auction-completed :auction-passed) true
    :bankruptcy                                             (= :bank to)
    false))

(defn- unpaid-mortgage-text
  "What a bankrupt player couldn't pay for a mortgaged property they had just
  been given, if that's the reason. earlier is the latest transaction first."
  [{:keys [player properties]} earlier]
  (let [[since [given & before]] (split-with settling? earlier)
        giver    (if (= player (:from given)) (:to given) (or (:from given) (:player given)))
        paid-for (set (map :property (filter #(= :acquisition (:type %)) since)))]
    (when-let [unpaid (first (filter #(and (contains? properties %)
                                           (not (paid-for %))
                                           (left-mortgaged? % giver before))
                                     (received given player)))]
      (let [{:keys [mortgage]} (get (util/board-prop->def defs/board) unpaid)
            label              (labels/property-label unpaid)]
        (if (= :mortgaged (:status (properties unpaid)))
          (str (money (util/mortgage-interest-fee mortgage)) " interest on " label "'s mortgage")
          (str (money (util/unmortgage-cost mortgage)) " to lift the mortgage on " label))))))

(defn- unpaid-bail-text
  "Bail, if a bankrupt player owed it for a third roll in jail without a
  double. The engine doesn't record that roll."
  [{:keys [player]} earlier]
  (let [last-three (->> earlier
                        (filter #(and (= player (:player %)) (#{:roll :move :bail} (:type %))))
                        (take 3)
                        (map #(or (:driver %) (:type %))))]
    (when (= [:roll :roll :incarceration] last-three)
      (str (money (some :bail (:cells defs/board))) " bail after a third roll in jail without a double"))))

(defn- unpaid-text
  "What a player did just before they went bankrupt, and what they couldn't
  pay, or nil if that isn't known. earlier is the latest transaction first."
  [{:keys [player to owed]} [{:keys [type reason]} :as earlier]]
  (when owed
    (let [square (labels/square-label (:after-cell (first (filter #(and (= :move (:type %)) (= player (:player %)))
                                                                  earlier))))]
      (cond
        (not= :bank to)
        (str " lands on " square ", can't pay " (money owed) " rent to " to)

        (or (= :card-draw type) (= :card reason))
        (str " draws a card, can't pay the " (money owed) " it costs")

        ;; Someone can collect money at Go on their way to a tax
        (or (= :move type) (= :allowance reason))
        (str " lands on " square ", can't pay " (money owed) " tax")))))

(defn- bankruptcy-text
  "owed in the transaction is what the player couldn't pay. The engine doesn't
  record that, so it's there only if a recording added it."
  [{:keys [player to cash cash-from-assets properties] :or {cash-from-assets 0} :as tx} completed earlier]
  (let [cash      (+ cash cash-from-assets)
        gets      (cond-> []
                    (pos? cash)      (conj (money cash))
                    (seq properties) (conj (counted (count properties) "property" "properties")))
        to-owner  (cond
                    (= :bank to)             nil
                    (contains? completed to) (str " completes " (groups-text (completed to)))
                    (seq gets)               (str " gets " (join-names gets)))
        to-bank   (when (= :bank to)
                    (or (unpaid-mortgage-text tx earlier) (unpaid-bail-text tx earlier)))
        unpaid    (when-not to-bank
                    (unpaid-text tx earlier))]
    (cond
      unpaid       (str player unpaid " and goes bankrupt" (when to-owner (str ". " to to-owner)))
      to-bank      (str player " goes bankrupt to the bank, unable to pay " to-bank)
      (= :bank to) (str player " goes bankrupt to the bank")
      :else        (str player " goes bankrupt to " to (when to-owner (str ", who" to-owner))))))

;; ======= Every entry =========================

(defn- total [k txs]
  (money (reduce + (map k txs))))

(defn- rewritten
  "The text of an entry, from the transactions it covers, or nil if the
  engine's own will do. earlier is the transactions before it, latest first."
  [[{:keys [type player property] :as tx} :as txs] completed earlier]
  (let [property (when property (labels/property-label property))]
    (case type
      :roll                (roll-text txs)
      :move                (move-text tx)
      :purchase            (str player " buys " property " for " (money (:price tx))
                                (and-completes (completed player)))
      :purchase-house      (str player " builds " (buildings-text txs) " for " (total :price txs))
      :sell-house          (str player " sells " (buildings-text txs) " for " (total :proceeds txs)
                                (houses-left-text txs))
      :liquidate-assets    (str player " sells all houses and hotels for " (money (:proceeds tx)))
      :payment             (case (:reason tx)
                             :card      (card-payment-text txs)
                             :allowance (str (:to tx) " collects " (money (:amount tx)) " at Go")
                             nil)
      :unmortgage-property (str player " lifts the " (lifted-mortgages-text txs) " for " (total :cost txs))
      :acquisition         (acquisition-text tx earlier)
      :bail                (let [[means _ roll] (:means tx)]
                             (when (= :roll means)
                               (str player " gets out of jail with a double " (first roll))))
      :trade               (trade-text tx completed)
      :bankruptcy          (bankruptcy-text tx completed earlier)
      ;; Workaround for a core issue: after a bankruptcy this can name the wrong player,
      ;; so nobody is named. https://github.com/jmshelby/monopoly/issues/56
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

(defn importance
  "A higher number for an entry that says more about its turn. tx is the last
  transaction it covers."
  [{:keys [moment]} {:keys [type status reason]}]
  (case (or moment type)
    :bankruptcy                                                           9
    :monopoly                                                             8
    :rent                                                                 7
    :purchase-house                                                       6
    (:purchase :auction-completed)                                        5
    :trade                                                                (if (= :accept status) 5 0)
    :payment                                                              (if (#{:rent :tax} reason) 4 0)
    :card-draw                                                            3
    (:auction-passed :sell-house :mortgage-property :unmortgage-property) 2
    :move                                                                 1 ; the end of a roll
    0))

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
                  earlier   (rseq (subvec transactions 0 (dec start)))
                  completed (->> monopolies
                                 (filter #(<= start (:tx %) end))
                                 (group-by (comp id->mark :player)))
                  completed (update-vals completed #(map :group %))]
              {:tx     end
               :text   (put-names-in (or (rewritten txs completed earlier) (tidy text)) mark->name)
               :moment (moment (first txs) completed)}))
          lines ends)))
