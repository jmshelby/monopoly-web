(ns jmshelby.monopoly-web.game.recording
  "Records one game for Watch, as plain data: the board after every turn,
  every move, the log, and the game's numbers."
  (:require
   [jmshelby.monopoly.analysis :as analysis]
   [jmshelby.monopoly.core :as core]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly.util :as util]
   [jmshelby.monopoly-web.game.log :as log]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.labels :refer [counted money number]]))

;; ======= Frames ==============================

(defn- playing? [player]
  (= :playing (:status player)))

(defn- seats
  "The seats of the players that f is true for."
  [f players]
  (into #{} (keep-indexed (fn [seat player] (when (f player) seat))) players))

(defn- frame
  "What there is to see at the end of a turn. player-id is whose turn it was."
  [{:keys [players transactions] :as state} player-id]
  ;; Workaround for a core issue: a player who goes bankrupt to the bank keeps
  ;; their cash, so anyone out of the game is shown with nothing.
  ;; https://github.com/jmshelby/monopoly/issues/48
  (let [of-players-still-in (fn [f] (mapv #(if (playing? %) (f %) 0) players))]
    {:tx     (count transactions)
     :player (.indexOf (mapv :id players) player-id)
     :cells  (mapv :cell-residency players)
     :cash   (of-players-still-in :cash)
     :worth  (of-players-still-in #(+ (:cash %) (util/player-property-sell-worth state (:id %))))
     :out    (seats (complement playing?) players)
     :jail   (seats #(and (playing? %) (:jail-spell %)) players)
     :owners (into {}
                   (for [[seat {:keys [properties]}] (map-indexed vector players)
                         [property {:keys [house-count status]}] properties]
                     [property (cond-> {:player seat :houses house-count}
                                 (= :mortgaged status) (assoc :mortgaged true))]))}))

;; ======= New monopolies ======================

(def ^:private street-groups
  "Each color group and its properties, in board order."
  (let [group (into {} (map (juxt :name :group-name)) (:properties defs/board))
        names (filter group (map :name (:cells defs/board)))]
    (for [g (distinct (map group names))]
      [g (filter #(= g (group %)) names)])))

(defn- full-groups
  "Every [player-index group] where the player owns the whole group."
  [{:keys [players]}]
  (for [[group names]               street-groups
        [seat {:keys [properties]}] (map-indexed vector players)
        :when (every? #(contains? properties %) names)]
    [seat group]))

(defn- new-monopolies
  "Color groups completed between two states, each pinned to the last
  transaction that gave its owner a property of the group."
  [before after players]
  (let [group->names (into {} street-groups)
        had          (set (full-groups before))
        start        (count (:transactions before))
        added        (map-indexed (fn [i tx] [(+ start i 1) tx])
                                  (subvec (:transactions after) start))]
    (for [[seat group :as full] (full-groups after)
          :when (not (had full))
          :let [in-group? (set (group->names group))
                seat-id   (:id (nth (:players after) seat))]]
      {:tx     (first (last (filter (fn [[_ tx]] (some in-group? (log/received tx seat-id))) added)))
       :player (:id (nth players seat))
       :group  group})))

;; ======= Numbers =============================

(defn- numbers
  "Totals for a finished game, as [{:title :rows [[label value]]}]."
  [{:keys [transactions] :as state} frames players winner]
  (let [{:keys [summary player-outcomes auctions]} (analysis/summarize-game state)
        {:keys [total-transactions economics]} summary
        seat-ids     (map :id (:players state))
        seat->name   (zipmap seat-ids (map :name players))
        seat->result (into {} (map (juxt :id identity)) player-outcomes)
        matching     (fn [wanted]
                       (filter #(= wanted (select-keys % (keys wanted))) transactions))
        how-many     (comp number count matching)
        bankruptcies (matching {:type :bankruptcy})]
    (cond->
     [{:title "The game"
       :rows  [["Turns" (number (count frames))]
               ["Rolls, payments, trades and other events" (number total-transactions)]]}
      {:title "Players"
       :rows  (mapv (fn [{:keys [id name]} seat-id]
                      (let [{:keys [status final-cash properties-owned net-worth]} (seat->result seat-id)]
                        [name (if (= :playing status)
                                (str (if (= id winner) "Won" "Still in") ", with "
                                     (money final-cash) " in cash, "
                                     (counted properties-owned "property" "properties")
                                     " and a net worth of " (money net-worth))
                                "Bankrupt")]))
                    players seat-ids)}
      {:title "Money and property"
       :rows  [["Cash of players still in"
                (money (reduce + (map :final-cash (filter playing? player-outcomes))))]
               ["Properties owned"
                (str (:total-properties economics) " of " (count (:properties defs/board)))]
               ["Taxes and card payments to the bank" (money (:money-to-bank economics))]
               ["Collected at Go and from cards" (money (:money-from-bank economics))]
               ["Rent paid"
                (money (reduce + (map :amount (matching {:type :payment :reason :rent}))))]
               ["Houses built" (how-many {:type :purchase-house :building-type :house})]
               ["Hotels built" (how-many {:type :purchase-house :building-type :hotel})]]}
      {:title "Trades and auctions"
       :rows  [["Trades made" (how-many {:type :trade :status :accept})]
               ["Trades declined" (how-many {:type :trade :status :decline})]
               ["Auctions started" (number (:total-initiated auctions))]
               ["Properties sold at auction" (number (:total-completed auctions))]
               ["Auctions with no bids" (number (:total-passed auctions))]]}]
      (seq bankruptcies)
      (conj {:title "Bankruptcies"
             :rows  (vec (for [{:keys [player to properties]} bankruptcies]
                           [(seat->name player)
                            (str "To " (seat->name to "the bank") ", with "
                                 (counted (count properties) "property" "properties"))]))}))))

;; ======= Reading a recording =================

(defn landings
  "How often each square had been landed on, as of a transaction."
  [moves tx]
  (let [counts (into-array (repeat (count (:cells defs/board)) 0))]
    (reduce (fn [_ [move-tx cell]]
              (if (<= move-tx tx)
                (aset counts cell (inc (aget counts cell)))
                (reduced nil)))
            nil
            moves)
    (vec counts)))

(def ^:private jail
  (first (keep-indexed (fn [cell {:keys [type]}] (when (= :jail type) cell))
                       (:cells defs/board))))

(defn- walk
  "The squares someone touches on the way from one to another, without the
  first. Only the card Go Back 3 Spaces goes backwards. It looks like going
  37 forwards, which no roll and no other card does."
  [from to]
  (let [cells    (count (:cells defs/board))
        distance (mod (- to from) cells)
        [n step] (if (= (- cells 3) distance) [3 dec] [distance inc])]
    (take n (rest (iterate #(mod (step %) cells) from)))))

(defn route
  "Every square the player touches in the turn of the frame at an index, from
  where they start, or nil if they don't move. Whoever is sent to jail goes
  there directly."
  [{:keys [frames moves]} index]
  (when (pos? index)
    (let [before                     (nth frames (dec index))
          {:keys [tx player] :as now} (nth frames index)
          stops                      (->> moves
                                          (drop-while #(<= (first %) (:tx before)))
                                          (take-while #(<= (first %) tx))
                                          (mapv second))
          sent?                      (and (= jail (peek stops)) (contains? (:jail now) player))
          start                      (nth (:cells before) player)]
      (when (seq stops)
        (cond-> (reduce (fn [squares stop] (into squares (walk (peek squares) stop)))
                        [start]
                        (if sent? (pop stops) stops))
          sent? (conj jail))))))

(defn frame-at-tx
  "The index of the first frame that shows a transaction."
  [frames tx]
  (loop [low 0 high (dec (count frames))]
    (if (< low high)
      (let [middle (quot (+ low high) 2)]
        (if (<= tx (:tx (nth frames middle)))
          (recur low middle)
          (recur (inc middle) high)))
      low)))

(defn board-at
  "The frame at an index, with :owners as the map of who owns what."
  [{:keys [boards frames]} index]
  (update (nth frames index) :owners #(nth boards %)))

(defn entries-by
  "How many entries of a log have happened by the frame at an index."
  [entries index]
  (count (take-while #(<= (:frame %) index) entries)))

;; ======= Recording ===========================

(defn- advance [state]
  (try
    {:state (core/advance-board state)}
    (catch :default e
      {:state state :error (or (ex-message e) (str e))})))

(defn- with-debts
  "A game that also records what a bankrupt player couldn't pay, as :owed in
  the transaction of their bankruptcy. The engine leaves that out."
  [state]
  (update-in state [:functions :make-requisite-payment]
             (fn [pay]
               (fn [before debtor creditor amount follow-up]
                 (let [after       (pay before debtor creditor amount follow-up)
                       ;; Someone who could pay their bail can then land on rent
                       ;; they can't pay, all as part of the first payment
                       unexplained (fn [i {:keys [type player owed]}]
                                     (when (and (= [:bankruptcy debtor] [type player]) (not owed))
                                       i))
                       bankruptcy  (first (keep-indexed unexplained (:transactions after)))]
                   (cond-> after
                     bankruptcy (assoc-in [:transactions bankruptcy :owed] amount)))))))

(defn- play-through
  "Plays a game as core/rand-game-end-state does, keeping a frame for the end
  of each turn. A turn lasts until another player does something, or the same
  one rolls again. So it has what someone does before they roll, such as
  paying bail, and what they build afterwards. Calls on-turn after each roll."
  [players on-turn]
  (loop [before     (with-debts (core/init-game-state (mapv #(play/spec % nil) players)))
         steps      0
         turn       nil ; {:player :rolled?}
         frames     []
         monopolies []]
    (let [{:keys [state error]} (advance before)
          player     (get-in before [:current-turn :player])
          added      (subvec (:transactions state) (count (:transactions before)))
          rolls?     (boolean (some #(= :roll (:type %)) added))
          new-turn?  (and (seq added)
                          (or (not= player (:player turn))
                              (and rolls? (:rolled? turn))))
          frames     (cond-> frames
                       (and turn new-turn?) (conj (frame before (:player turn))))
          turn       (cond
                       new-turn? {:player player :rolled? rolls?}
                       rolls?    (assoc turn :rolled? true)
                       :else     turn)
          monopolies (into monopolies (new-monopolies before state players))]
      (when rolls? (on-turn))
      (if (or error (= :complete (:status state)) (>= steps play/max-steps))
        {:state      state
         :error      error
         :frames     (conj frames (frame state (or (:player turn) player)))
         :monopolies monopolies}
        (recur state (inc steps) turn frames monopolies)))))

(def everyone-bankrupt
  "The message of a game that ends without anyone left."
  "Everyone went bankrupt")

(defn- outcome [{:keys [state error]} players]
  (let [still-in (for [[player seat] (map vector players (:players state))
                       :when (playing? seat)]
                   (:id player))]
    (cond
      error                  {:status :error :winner nil :message error}
      (empty? still-in)      {:status :error :winner nil :message everyone-bankrupt}
      (= 1 (count still-in)) {:status :won :winner (first still-in) :message nil}
      :else                  {:status :limit :winner nil :message nil})))

(defn- with-boards
  "Stores who owns what once for all the frames that share it, as it takes
  up most of a recording. :boards has each version in the order they
  appear, and a frame's :owners becomes an index into it."
  [{:keys [frames] :as recording}]
  (let [boards (vec (distinct (map :owners frames)))
        index  (zipmap boards (range))]
    (assoc recording
           :boards boards
           :frames (mapv #(update % :owners index) frames))))

(defn- with-headlines
  "Adds the position in the log of each turn's most important entry to its
  frame, as :headline. It's the last one, if several matter as much."
  [frames log transactions]
  (let [entries    (group-by #(:frame (nth log %)) (range (count log)))
        importance (fn [index]
                     (let [entry (nth log index)]
                       (log/importance entry (nth transactions (dec (:tx entry))))))]
    (vec (map-indexed (fn [index frame]
                        (assoc frame :headline (when-let [indexes (entries index)]
                                                 (apply max-key importance indexes))))
                      frames))))

(defn record
  "Plays one game and records it. players are in playing order. The same
  seed plays the same game. on-turn is called with nothing after each turn,
  as a long game can take a while."
  ([players seed] (record players seed (constantly nil)))
  ([players seed on-turn]
   (let [seed (rng/normalize seed)]
     (binding [rng/*rng* (rng/make seed)]
       (let [{:keys [state frames monopolies] :as game} (play-through players on-turn)
             outcome (outcome game players)
             log     (mapv #(assoc % :frame (frame-at-tx frames (:tx %)))
                           (log/entries state players monopolies))]
         (with-boards
           {:seed    seed
            :players (vec players)
            :frames  (with-headlines frames log (:transactions state))
            :moves   (into []
                           (keep-indexed (fn [i {:keys [type after-cell]}]
                                           (when (= :move type) [(inc i) after-cell])))
                           (:transactions state))
            :log     log
            :numbers (numbers state frames players (:winner outcome))
            :outcome outcome}))))))
