(ns jmshelby.monopoly-web.worker-test
  (:require
   [cljs.test :refer [deftest is]]
   [clojure.edn :as edn]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.game.recording :as recording]
   [jmshelby.monopoly-web.player-eval :as player-eval]
   [jmshelby.monopoly-web.worker :as worker]))

(def players
  [{:id "you" :name "You" :color 0 :strategy :custom :settings {}}
   {:id "m" :name "Maya" :color 1 :strategy :steady :settings {}}
   {:id "n" :name "Nina" :color 2 :strategy :cautious :settings {}}])

(defn- replies
  "Everything the worker posts for a job."
  [job]
  (let [posted (atom [])]
    (worker/run-job! job #(swap! posted conj %))
    @posted))

(deftest plays-every-game-in-order
  (with-redefs [play/max-steps 30]
    (let [ps     (rest players)
          posted (replies {:kind :games :players ps :seeds [3 1 2] :code nil})]
      (is (= [:result :result :result :finished] (map :type posted)))
      (is (= (map #(play/play-game ps % nil) [3 1 2])
             (map :value (butlast posted))))
      (is (= posted (edn/read-string (pr-str posted)))))))

(deftest lab-code-is-compiled-once-per-job
  (with-redefs [play/max-steps 30]
    (let [compile-player player-eval/compile-player
          compiled       (atom 0)
          code           "(defn decide [_ _ method _] (if (= method :take-turn) {:action :done} {:action :decline}))"]
      (with-redefs [player-eval/compile-player (fn [code] (swap! compiled inc) (compile-player code))]
        (let [posted (replies {:kind :games :players players :seeds [1 2 3] :code code})]
          (is (= [:result :result :result :finished] (map :type posted)))
          (is (= 1 @compiled)))))))

(deftest broken-lab-code-plays-nothing
  (is (= [{:type :error :message "Your code needs a function called decide." :line nil}]
         (replies {:kind :games :players players :seeds [1 2] :code ""})))
  (let [[reply & others] (replies {:kind :games :players players :seeds [1 2] :code "(def x 1)\n(defn decide [] (nope))"})]
    (is (empty? others))
    (is (= [:error 2] ((juxt :type :line) reply)))
    (is (re-find #"nope" (:message reply)))))

(deftest records-a-game-to-watch
  (with-redefs [play/max-steps 30]
    (let [ps     (vec (rest players))
          posted (remove #(= {:type :progress} %) (replies {:kind :watch :players ps :seed 5}))]
      (is (= [{:type :result :value (recording/record ps 5)} {:type :finished}] posted)))))

(deftest shows-progress-a-few-times-a-second
  (let [now      js/performance.now
        clock    (atom 1000)
        turn-ms  20
        turns    500
        posted   (with-redefs [recording/record (fn
                                                 ([_ _])
                                                 ([_ _ on-turn]
                                                  (dotimes [_ turns]
                                                    (swap! clock + turn-ms)
                                                    (on-turn))
                                                  :recording))]
                  (set! js/performance.now #(deref clock))
                  (try
                    (replies {:kind :watch :players [] :seed 1})
                    (finally (set! js/performance.now now))))
        progress (count (filter #(= {:type :progress} %) posted))
        seconds  (/ (* turns turn-ms) 1000)]
    (is (= {:type :progress} (first posted)))
    (is (<= (* 2 seconds) progress (* 5 seconds)))
    (is (= [{:type :result :value :recording} {:type :finished}] (drop progress posted)))))
