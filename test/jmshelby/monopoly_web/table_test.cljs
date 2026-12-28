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

(def zwj "\u200d")
(def family (str "👨" zwj "👩" zwj "👧"))

(defn- tag-flag
  "A flag such as England's (gbeng): a black flag, then invisible letters."
  [letters]
  (apply str "🏴" (map #(js/String.fromCodePoint (+ 0xE0000 (.charCodeAt % 0)))
                      (str letters "\u007f"))))

(defn- renamed
  "The first player's name after typing this one."
  [typed]
  (let [table [{:id "a" :name "First" :color 0} {:id "b" :name "Second" :color 1}]]
    (:name (first (t/rename table "a" typed)))))

(defn- same-name? [a b]
  (let [table [{:id "a" :name a :color 0} {:id "b" :name "Someone" :color 1}]]
    (= "That name is taken" (t/name-error table "b" b))))

(deftest names-are-cleaned
  (doseq [[typed cleaned]
          {"Al   B"                 "Al B"
           "\tAl\u00a0\n\u3000B\r"  "Al B"
           "Jose\u0301"             "Jos\u00e9"
           "L\u0000e\u0007o\u009f"  "Leo"
           "L\ue000eo\uf8ff"        "Leo"
           "Leo\udb80\udc00"        "Leo"
           "A \ue000 B"             "A B"
           "\u2067Al\u2069 \u200fB"  "Al B"
           "Jose\u0007\u0301"       "Jos\u00e9"}]
    (is (= cleaned (renamed typed)))
    (is (= cleaned (renamed cleaned)))))

(deftest names-cannot-turn-the-text-around
  (doseq [hidden ["\u061c" "\u200e" "\u200f" "\u202a" "\u202b" "\u202c" "\u202d" "\u202e"
                  "\u2066" "\u2067" "\u2068" "\u2069"]]
    (is (= "Leo" (renamed (str hidden "Le" hidden "o" hidden))))
    (is (= "محمد" (renamed (str hidden "محمد"))))
    (is (= family (renamed (str family hidden))))))

(deftest usable-names-stay-as-typed
  (doseq [typed ["Leo" "*Leo*" "O'Brien-Smith" "José" "李小龙" "Дмитрий" "محمد" "דוד" "สมชาย" "$1" "\"B\""
                 "🙂" "❤️" "1️⃣" "👍🏽" "🇫🇷" family (str "🏳️" zwj "🌈") (str "👩🏽" zwj "⚕️")
                 (tag-flag "gbeng") "علی\u200cرضا"]]
    (is (= typed (renamed typed)))))

(deftest names-with-nothing-to-see
  (let [t (t/starting-table)]
    (doseq [typed ["" "\u200b" "\u2060" "\u200e" "\u3164" "\u2800" "\uffa0" "\ufeff" "\u00ad" "\ufe0f" zwj
                   "\u0000" "\ue000" " \u200b \u200b " "\u00a0"]]
      (is (= "Enter a name" (t/name-error t (:id (first t)) typed)))
      (is (= t (t/rename t (:id (first t)) typed))))))

(deftest names-that-look-the-same-are-taken
  (doseq [[a b] [["José" "JOSE\u0301"]
                 ["Al B" "al \u00a0 b"]
                 ["Leo" "Le\u200bo"]
                 ["Leo" "Le\ufeffo"]
                 ["Leo" "Leo \u200b"]
                 ["Al B" "Al \u200b B"]
                 ["Leo" (str "Leo" zwj)]
                 ["Leo" "\u202eLeo"]
                 ["Leo" "L\ue000eo"]
                 ["\u01f0" "J\u030c"]
                 ["❤️" "❤"]
                 [family (str family "\u200b")]]]
    (is (same-name? a b))
    (is (same-name? b a))))

(deftest names-that-look-different-are-not
  (doseq [[a b] [["Jose" "José"]
                 ["AlB" "Al B"]
                 [family "👨👩👧"]
                 [(tag-flag "gbeng") (tag-flag "gbsct")]
                 [(tag-flag "gbeng") "🏴"]
                 ["👍" "👍🏽"]]]
    (is (not (same-name? a b)))
    (is (not (same-name? b a)))))

(deftest name-length-is-what-people-see
  (let [t    (t/starting-table)
        fits #(nil? (t/name-error t (:id (first t)) (apply str (repeat %2 %1))))]
    (doseq [character ["x" "é" "x\u0323\u0301" "李" "🙂" "❤️" "1️⃣" "👍🏽" "🇫🇷" family (str "🏳️" zwj "🌈")
                       (str "👩🏽" zwj "⚕️") (tag-flag "gbeng") "กำ" "ที่" "कि" "x\u200b"]]
      (testing character
        (is (fits character 14))
        (is (not (fits character 15)))))
    (testing "no emoji is made of more than four others"
      (is (fits (str family zwj "👦") 14))
      (is (not (fits (str/join zwj (repeat 100 "🙂")) 1))))))

(deftest names-too-long-to-clean
  (let [t     (t/starting-table)
        id    (:id (first t))
        times #(apply str (repeat %1 %2))]
    (is (nil? (t/name-error t id (str "Zed" (times 997 "\u200b")))))
    (doseq [typed [(str "Zed" (times 998 "\u200b")) (times 1001 " ") (times 1001 "x")]]
      (is (= "Use 14 characters or fewer" (t/name-error t id typed)))
      (is (= t (t/rename t id typed))))
    (testing "a name can grow when it's cleaned, and still has to fit the next time it's loaded"
      (let [doubles #(str "e" (times % "\u0344"))
            fits    (t/rename t id (doubles 500))]
        (is (= 1000 (count (:name (first fits)))))
        (is (= fits (t/restore fits)))
        (is (= "Use 14 characters or fewer" (t/name-error t id (doubles 501))))
        (is (= t (t/rename t id (doubles 501))))))
    (testing "cleaning these would take seconds"
      (let [slow    (str "e" (times 40000 "\u0301\u0323"))
            started (js/Date.now)]
        (is (some? (t/name-error t id slow)))
        (is (valid? (t/restore (assoc-in t [0 :name] slow))))
        (is (valid? (t/restore (assoc-in t [3 :name] slow))))
        (is (< (- (js/Date.now) started) 500))))))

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

(deftest restoring-cleans-names
  (let [t (t/starting-table)]
    (doseq [[saved cleaned] {" Zed\n"                                 "Zed"
                             (str (apply str (repeat 500 " ")) "Zed") "Zed"
                             "Al  B"                                  "Al B"
                             "Jose\u0301"                             "José"
                             "Z\ue000ed"                              "Zed"}]
      (is (= (assoc-in t [0 :name] cleaned)
             (t/restore (assoc-in t [0 :name] saved)))))))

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
             "invisible name"      (assoc-in t [0 :name] "\u200b")
             "same name, spaced"   (-> t (assoc-in [0 :name] "Al B") (assoc-in [1 :name] "Al  B"))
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
