(ns jmshelby.monopoly-web.table-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.edn :as edn]
   [clojure.string :as str]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly-web.strategies :as s]
   [jmshelby.monopoly-web.strategies-test :refer [tunable]]
   [jmshelby.monopoly-web.table :as t]))

(defn- valid? [table]
  (and (vector? table)
       (<= 2 (count table) 6)
       (every? #(= #{:id :name :color :strategy :settings} (set (keys %))) table)
       (every? #(nil? (t/name-error table (:id %) (:name %))) table)
       (every? (comp string? :id) table)
       (apply distinct? (map :id table))
       (every? #{0 1 2 3 4 5} (map :color table))
       (apply distinct? (map :color table))
       (every? (comp s/entry :strategy) table)
       (every? #(= (:settings %) (s/clean-settings (:strategy %) (:settings %))) table)))

(deftest starting-table
  (let [t (t/starting-table)]
    (is (= [:shark :steady :cautious :impulsive] (map :strategy t)))
    (is (= [0 1 2 3] (map :color t)))
    (is (apply distinct? (map :name t)))
    (is (apply distinct? (map :id t)))
    (is (valid? t))))

(deftest name-list
  (is (<= 40 (count t/first-names)))
  (is (apply distinct? (map str/lower-case t/first-names)))
  (is (every? #(<= 1 (count %) 14) t/first-names)))

(deftest new-players
  (let [t (t/starting-table)
        p (t/new-player t)]
    (is (= {:color 4 :strategy s/default-id :settings {}} (select-keys p [:color :strategy :settings])))
    (is (= t (pop (t/add-player t))))
    (is (valid? (t/add-player t)))))

(deftest names-stay-unique
  (dotimes [_ 200]
    (let [six (t/add-player (t/add-player (t/starting-table)))]
      (is (= 6 (count six) (count (set (map :name six)))))
      (is (= six (t/add-player six))))))

(deftest new-names-avoid-typed-names-in-any-case
  (let [spare "Zed"]
    (with-redefs [t/first-names ["Leo" "Maya" spare]]
      (dotimes [_ 20]
        (is (= spare (:name (t/new-player [{:id "a" :name "LEO" :color 0}
                                           {:id "b" :name "maya" :color 1}]))))))))

(deftest renaming
  (let [t (t/starting-table) [a b] t]
    (is (= "Enter a name" (t/name-error t (:id a) "  ")))
    (is (= "Enter a name" (t/name-error t (:id a) nil)))
    (is (= "That name is taken" (t/name-error t (:id a) (str/upper-case (:name b)))))
    (is (= "That name is taken" (t/name-error t (:id a) (str " " (:name b) " "))))
    (is (= "Use 14 characters or fewer" (t/name-error t (:id a) "Bartholomew-the-3rd")))
    (is (= t (t/rename t (:id a) (:name b))))
    (is (= "Zed" (:name (first (t/rename t (:id a) " Zed ")))))
    (testing "exactly 14 characters fit, not counting spaces around them"
      (is (nil? (t/name-error t (:id a) " Bartholomew-14 ")))
      (is (some? (t/name-error t (:id a) "Bartholomew-014"))))
    (testing "a player's own name in another case is fine"
      (is (nil? (t/name-error t (:id a) (str/upper-case (:name a))))))))

(deftest order-and-color
  (let [t (t/starting-table) [a b c d] t]
    (is (= [b a c d] (t/move t (:id a) 1)))
    (is (= [a b d c] (t/move t (:id d) -1)))
    (is (= t (t/move t (:id a) -1) (t/move t (:id d) 1)))
    (is (= (:color b) (:color (last (t/add-player (t/remove-player t (:id b)))))))
    (is (= 2 (count (reduce t/remove-player t (map :id t)))))
    (is (every? vector? [(t/move t (:id a) 1) (t/remove-player t (:id a))]))))

(deftest unknown-players-change-nothing
  (let [t (t/starting-table)]
    (is (= t
           (t/move t "nobody" 1)
           (t/remove-player t "nobody")
           (t/rename t "nobody" "Zed")
           (t/set-strategy t "nobody" :steady)
           (t/set-setting t "nobody" :reserve 1)))))

(deftest changing-strategies
  (binding [s/*site-entries* [tunable]]
    (let [t     (t/starting-table)
          [a b] t
          tuned (-> t
                    (t/set-strategy (:id a) :tunable)
                    (t/set-strategy (:id b) :tunable)
                    (t/set-setting (:id a) :reserve 400))]
      (is (= {:reserve 400 :style :calm} (:settings (first tuned))))
      (testing "settings belong to the player"
        (is (= {:reserve 200 :style :calm} (:settings (second tuned)))))
      (testing "settings are kept within their limits"
        (is (= {:reserve 1000 :style :calm}
               (:settings (first (t/set-setting tuned (:id a) :reserve 9999)))))
        (is (= tuned (t/set-setting tuned (:id a) :junk 1))))
      (testing "a new strategy starts from its own defaults"
        (is (= t (-> tuned
                     (t/set-strategy (:id a) (:strategy a))
                     (t/set-strategy (:id b) (:strategy b)))))
        (is (= {:reserve 200 :style :calm}
               (:settings (first (-> tuned
                                     (t/set-strategy (:id a) :shark)
                                     (t/set-strategy (:id a) :tunable))))))))))

(deftest shuffling-strategies
  (binding [s/*site-entries* [tunable]
            rng/*rng*        (rng/make 1)]
    (let [t      (t/starting-table)
          tables (repeatedly 50 #(t/shuffle-strategies t))]
      (is (every? valid? tables))
      (is (every? #(= (map (juxt :id :name :color) t) (map (juxt :id :name :color) %)) tables))
      (testing "any strategy can come up, for any player"
        (doseq [seat (range 4)]
          (is (= (set (map :id (s/entries))) (set (map #(:strategy (nth % seat)) tables)))))))))

(deftest restoring-saved-tables
  (let [t (t/starting-table)]
    (is (= t (t/restore t)))
    (is (= t (t/restore (edn/read-string (pr-str t)))))
    (is (= :steady (:strategy (first (t/restore (assoc-in t [0 :strategy] :retired))))))
    (doseq [junk [nil 7 [] [{}] "x" (vec (take 1 t)) (assoc-in t [0 :name] (:name (second t)))]]
      (is (<= 2 (count (t/restore junk)) 6))
      (is (every? :name (t/restore junk))))))

(deftest restoring-swaps-only-an-unknown-strategy
  (let [t       (t/move (t/starting-table) (:id (first (t/starting-table))) 1)
        retired (update t 0 assoc :strategy :retired :settings {:junk 1})]
    (is (= (update t 0 assoc :strategy s/default-id :settings {})
           (t/restore retired)))
    (is (= s/default-id (:strategy (first (t/restore (assoc-in t [0 :strategy] :custom))))))))

(deftest restoring-cleans-settings
  (binding [s/*site-entries* [tunable]]
    (let [t     (t/starting-table)
          tuned (t/set-setting (t/set-strategy t (:id (first t)) :tunable) (:id (first t)) :reserve 400)
          with  #(:settings (first (t/restore (assoc-in tuned [0 :settings] %))))]
      (is (= tuned (t/restore tuned)))
      (is (= {:reserve 200 :style :wild} (with {:reserve "400" :style :wild})))
      (is (= {:reserve 200 :style :calm} (with nil) (with 7))))))

(deftest restoring-damaged-tables
  (let [t (t/add-player (t/add-player (t/starting-table)))]
    (doseq [[what damaged]
            {"shared id"           (assoc-in t [0 :id] (:id (second t)))
             "missing id"          (update t 0 dissoc :id)
             "repeated color"      (assoc-in t [0 :color] 1)
             "missing colors"      (mapv #(dissoc % :color) t)
             "color out of range"  (assoc-in t [0 :color] 6)
             "color of wrong type" (assoc-in t [0 :color] "0")
             "same name, any case" (assoc-in t [0 :name] (str/upper-case (:name (second t))))
             "blank name"          (assoc-in t [0 :name] " ")
             "long name"           (assoc-in t [0 :name] "Bartholomew-the-3rd")
             "name of wrong type"  (assoc-in t [0 :name] 7)
             "too many players"    (conj t (assoc (first t) :id "x" :name "Extra"))
             "not players"         [1 "two" nil]
             "a map"               {:a 1 :b 2}
             "a map of players"    (zipmap (range) t)}]
      (testing what
        (let [restored (t/restore damaged)]
          (is (valid? restored))
          (is (= [:shark :steady :cautious :impulsive] (map :strategy restored))))))))
