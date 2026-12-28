(ns jmshelby.monopoly-web.sample-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.sample :as sample]
   [jmshelby.monopoly-web.strategies :as strategies]))

(deftest sample-run
  (let [{:keys [players results]} sample/showdown]
    (is (= 500 (count results)))
    (is (= [["Leo" 200 40] ["Maya" 182 36.4] ["Nina" 89 17.8] ["Omar" 27 5.4]]
           (map (juxt (comp :name :player) :wins :rate) (results/player-results players results))))
    (is (= 2 (count (remove :winner results))))
    (is (every? strategies/entry (map :strategy players)))
    (testing "home says that Leo and Maya play the same strategy"
      (is (apply = (map :strategy (filter (comp #{"Leo" "Maya"} :name) players)))))))

(def ^:private streets
  (->> (:properties defs/board)
       (filter #(= :street (:type %)))
       (group-by :group-name)))

(deftest sample-frame
  (let [{:keys [frame players turn turns]} sample/watched
        {:keys [cells cash worth out owners]} frame
        full-groups (for [[group properties] streets
                          :let [holders (map (comp :player owners :name) properties)]
                          :when (and (every? some? holders) (apply = holders))]
                      group)]
    (is (< 0 turn turns))
    (testing "everyone is still in"
      (is (= 4 (count players) (count cells) (count cash) (count worth)))
      (is (every? pos? worth))
      (is (= #{} out)))
    (testing "real properties, held by players at the table"
      (is (every? (set (map :name (:properties defs/board))) (keys owners)))
      (is (every? #(< -1 % 4) (map :player (vals owners))))
      (is (every? #(<= 0 % 5) (map :houses (vals owners)))))
    (testing "well into a game: monopolies, houses and hotels"
      (is (<= 3 (count full-groups)))
      (is (<= 2 (count (filter #(= 5 (:houses %)) (vals owners)))))
      (is (some #(< 0 (:houses %) 5) (vals owners))))))
