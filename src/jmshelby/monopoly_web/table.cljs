(ns jmshelby.monopoly-web.table
  "The table: a vector of players in playing order. A player is
  {:id :name :color :strategy :settings}. The id and color stay with
  the player when anything else changes."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly-web.strategies :as strategies]))

(def min-players 2)
(def max-players 6)
(def max-name-length 14)

(def ^:private colors (range max-players))

(def ^:private starting-strategies [:shark :steady :cautious :impulsive])

(def first-names
  ["Alice" "Amy" "Anna" "Ben" "Beth" "Carl" "Chloe" "Clara" "Dan" "David"
   "Ella" "Emma" "Eric" "Eva" "Finn" "Frank" "Grace" "Hank" "Helen" "Henry"
   "Ivy" "Jack" "James" "Jane" "Julia" "Kate" "Laura" "Leo" "Lily" "Lucy"
   "Maria" "Mark" "Maya" "Mia" "Nina" "Noah" "Oliver" "Omar" "Oscar" "Paul"
   "Rosa" "Ruth" "Sam" "Sara" "Simon" "Sofia" "Tom" "Victor" "Will" "Zoe"])

(defn- name-key
  "Names with the same key count as the same name."
  [s]
  (str/lower-case (str/trim s)))

(defn- update-player [table id f & args]
  (mapv #(if (= id (:id %)) (apply f % args) %) table))

(defn- with-strategy [player strategy]
  (assoc player
         :strategy strategy
         :settings (strategies/default-settings strategy)))

(defn new-player
  "A player who could join this table."
  [table]
  (let [names-taken  (set (map (comp name-key :name) table))
        colors-taken (set (map :color table))]
    (with-strategy
      {:id    (str (random-uuid))
       :name  (rng/rand-nth (vec (remove (comp names-taken name-key) first-names)))
       :color (first (remove colors-taken colors))}
      strategies/default-id)))

(defn add-player [table]
  (if (< (count table) max-players)
    (conj table (new-player table))
    table))

(defn starting-table []
  (reduce (fn [table strategy]
            (conj table (with-strategy (new-player table) strategy)))
          []
          starting-strategies))

(defn remove-player [table id]
  (if (> (count table) min-players)
    (filterv #(not= id (:id %)) table)
    table))

(defn name-error
  "Why this player can't have this name, or nil if they can."
  [table id name]
  (let [trimmed (str/trim (str name))
        others  (remove #(= id (:id %)) table)]
    (cond
      (= "" trimmed)
      "Enter a name"

      (> (count trimmed) max-name-length)
      (str "Use " max-name-length " characters or fewer")

      (some #(= (name-key trimmed) (name-key (:name %))) others)
      "That name is taken")))

(defn rename
  "Leaves the table as it is if the name can't be used."
  [table id name]
  (if (name-error table id name)
    table
    (update-player table id assoc :name (str/trim name))))

(defn set-strategy
  "Settings go back to the new strategy's defaults."
  [table id strategy]
  (update-player table id with-strategy strategy))

(defn set-setting [table id k v]
  (update-player table id
                 (fn [{:keys [strategy settings] :as player}]
                   (assoc player :settings
                          (strategies/clean-settings strategy (assoc settings k v))))))

(defn move
  "Move a player by delta places, stopping at either end."
  [table id delta]
  (if-let [player (first (filter #(= id (:id %)) table))]
    (let [others         (remove #(= id (:id %)) table)
          from           (count (take-while #(not= id (:id %)) table))
          to             (-> (+ from delta) (max 0) (min (count others)))
          [before after] (split-at to others)]
      (vec (concat before [player] after)))
    table))

(defn shuffle-strategies
  "Give every player a random strategy."
  [table]
  (let [ids (mapv :id (strategies/entries))]
    (mapv #(with-strategy % (rng/rand-nth ids)) table)))

(defn- valid-player? [{:keys [id name color]}]
  (and (string? id)
       (string? name)
       (some #(= color %) colors)))

(defn- valid-table? [data]
  (and (sequential? data)
       (<= min-players (count data) max-players)
       (every? map? data)
       (every? valid-player? data)
       (apply distinct? (map :id data))
       (apply distinct? (map :color data))
       (not-any? #(name-error data (:id %) (:name %)) data)))

(defn- restore-player [{:keys [strategy settings] :as player}]
  (let [player (select-keys player [:id :name :color])]
    (if (strategies/entry strategy)
      (assoc player
             :strategy strategy
             :settings (strategies/clean-settings strategy settings))
      (with-strategy player strategies/default-id))))

(defn restore
  "The table from saved data, or a new starting table if the data isn't
  one. A strategy that no longer exists becomes the default."
  [data]
  (if (valid-table? data)
    (mapv restore-player data)
    (starting-table)))
