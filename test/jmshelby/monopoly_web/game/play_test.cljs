(ns jmshelby.monopoly-web.game.play-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.edn :as edn]
   [jmshelby.monopoly.core :as core]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.strategies :as strategies]
   [jmshelby.monopoly-web.strategies-test :refer [tunable]]
   [jmshelby.monopoly-web.table :as table]))

(def p
  (let [[_ b :as t] (table/starting-table)]
    (table/set-strategy t (:id b) :shark)))

(def ids (set (map :id p)))

(defn- replay
  "The engine's own full record of a game that play-game reported."
  [{:keys [seats seed]}]
  (let [by-id (into {} (map (juxt :id identity)) p)]
    (core/rand-game-end-state (mapv #(play/spec (by-id %) nil) seats) 1500 {:seed seed})))

(deftest results-belong-to-players
  (let [r (play/play-game p 42 nil)]
    (is (= ids (set (:seats r))))
    (is (contains? ids (:winner r)))
    (is (= r (play/play-game p 42 nil)))
    (is (not-any? #(re-find #"transactions$" (name %)) (keys r)))
    (is (= r (edn/read-string (pr-str r))))
    (is (< (count (pr-str r)) 3000))))

(deftest reports-every-turn
  (let [asked   (atom [])
        turns   (atom 0)
        steady  (strategies/decide-fn :steady {})
        decide  (fn [state player method params]
                  (swap! asked conj method)
                  (steady state player method params))
        players (mapv #(assoc % :strategy :custom) p)]
    (is (= (play/play-game players 42 decide)
           (do (reset! asked [])
               (play/play-game players 42 decide #(swap! turns inc)))))
    (is (= {:take-turn @turns} (select-keys (frequencies @asked) [:take-turn])))
    (is (<= 1 @turns play/max-steps))
    (testing "and nothing else, as only turns are limited in number"
      (is (every? (set @asked) [:raise-funds :property-option :auction-bid]))))
  (testing "for the site's strategies too, without changing the game"
    (let [turns (atom 0)]
      (is (= (play/play-game p 42 nil) (play/play-game p 42 nil #(swap! turns inc))))
      (is (pos? @turns)))))

(deftest questions-from-lab-code-are-not-turns
  ;; Lab code gets the other players' functions along with the game state, and
  ;; can keep them for its next games
  (let [asking?   (atom false)
        kept      (atom #{})
        by-engine (atom 0)
        turns     (atom 0)
        steady    (strategies/decide-fn :steady {})
        nosy      (fn [state player method params]
                    (when-not @asking?
                      (when (= :take-turn method)
                        (swap! by-engine inc))
                      (swap! kept into (map :function (:players state)))
                      (reset! asking? true)
                      (doseq [f @kept]
                        (f state player :take-turn {:actions-available #{:done}}))
                      (reset! asking? false)
                      (steady state player method params)))
        players   (mapv #(assoc % :strategy :custom) p)]
    ;; An error in the middle of a decision doesn't affect the games after it
    (is (:had-exception (play/play-game players 1 (fn [& _] (throw (js/Error. "broken"))))))
    (with-redefs [play/max-steps 60]
      (doseq [seed [1 2]]
        (is (not (:had-exception (play/play-game players seed nosy #(swap! turns inc)))))))
    (is (= 8 (count @kept)))
    (is (= 122 @by-engine @turns))))

(deftest a-custom-player-needs-a-function
  (is (thrown-with-msg? ExceptionInfo #"Unknown player profile"
                        (play/play-game (assoc-in p [0 :strategy] :custom) 1 nil))))

(deftest seats-are-shuffled
  (with-redefs [play/max-steps 1]
    (let [firsts (frequencies (map #(first (:seats (play/play-game p % nil))) (range 40)))]
      (is (= 4 (count firsts))))))

(deftest reported-seed-replays-the-game
  (let [r        (play/play-game p 7 nil)
        game     (replay r)
        txs      (:transactions game)
        seat->id (zipmap (map :id (:players game)) (:seats r))]
    (is (= (:transaction-count r) (count txs)))
    (is (= (:turn-count r) (count (filter #(= :roll (:type %)) txs))))
    (is (= [(:winner r)]
           (for [{:keys [id status]} (:players game) :when (= :playing status)]
             (seat->id id))))
    (is (= (map :strategy (map (into {} (map (juxt :id identity)) p) (:seats r)))
           (:seat-profiles r)))
    (is (= 3 (count (:sample-auctions r))))
    (is (= (take 3 (for [tx txs :when (= :auction-completed (:type tx))]
                     {:property     (:property tx)
                      :winner       (seat->id (:winner tx))
                      :winning-bid  (:winning-bid tx)
                      :participants (map seat->id (:participants tx))}))
           (:sample-auctions r)))))

(deftest a-game-without-a-winner
  (with-redefs [play/max-steps 20]
    (let [r (play/play-game p 1 nil)]
      (is (nil? (:winner r)))
      (is (:hit-failsafe r))
      (is (= r (edn/read-string (pr-str r)))))))

(deftest a-throwing-player-is-reported
  (let [r (play/play-game (assoc-in p [0 :strategy] :custom) 1 (fn [& _] (throw (js/Error. "boom"))))]
    (is (nil? (:winner r)))
    (is (= "boom" (:exception-message r)))
    (is (= r (edn/read-string (pr-str r))))))

(deftest specs
  (let [custom (fn [& _])]
    (is (= {:profile :custom :function custom} (play/spec {:strategy :custom :settings {}} custom))))
  (is (= {:profile :shark :function (strategies/decide-fn :shark {})}
         (play/spec {:strategy :shark :settings {}} nil)))
  (binding [strategies/*site-entries* [tunable]]
    (let [{:keys [function]} (play/spec {:strategy :tunable :settings {:reserve 400 :style :wild}} nil)]
      (is (= {:reserve 400 :style :wild} (function)))))
  (is (= 1500 play/max-steps)))
