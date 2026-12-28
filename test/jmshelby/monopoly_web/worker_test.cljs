(ns jmshelby.monopoly-web.worker-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.edn :as edn]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.game.recording :as recording]
   [jmshelby.monopoly-web.player-eval :as player-eval]
   [jmshelby.monopoly-web.worker :as worker]))

(def players
  [{:id "you" :name "You" :color 0 :strategy :custom :settings {}}
   {:id "m" :name "Maya" :color 1 :strategy :steady :settings {}}
   {:id "n" :name "Nina" :color 2 :strategy :cautious :settings {}}])

(defn- all-replies
  "Everything the worker posts for a job."
  [job]
  (let [posted (atom [])]
    (worker/run-job! job #(swap! posted conj %))
    @posted))

(defn- replies [job]
  (remove #(= {:type :progress} %) (all-replies job)))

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
          posted (replies {:kind :watch :players ps :seed 5})]
      (is (= [{:type :result :value (recording/record ps 5)} {:type :finished}] posted)))))

(defn- with-clock
  "Run f with a clock that only moves by calling the function that f gets."
  [f]
  (let [now   js/performance.now
        clock (atom 1000)]
    (set! js/performance.now #(deref clock))
    (try
      (f #(swap! clock + %))
      (finally (set! js/performance.now now)))))

(deftest shows-progress-a-few-times-a-second
  (with-clock
    (fn [pass-ms]
      (let [take-turns (fn [on-turn]
                         (dotimes [_ 250]
                           (pass-ms 20)
                           (on-turn)))]
        (with-redefs [play/play-game   (fn
                                         ([_ _ _])
                                         ([_ _ _ on-turn] (take-turns on-turn) :game))
                      recording/record (fn
                                         ([_ _])
                                         ([_ _ on-turn] (take-turns on-turn) :game))]
          (doseq [job [{:kind :watch :players [] :seed 1}
                       {:kind :games :players [] :seeds [1]}]]
            (testing (:kind job)
              (let [posted   (all-replies job)
                    progress (count (filter #(= {:type :progress} %) posted))]
                (is (= {:type :progress} (first posted)))
                (is (<= 10 progress 25) "in 5 seconds")
                (is (= [{:type :result :value :game} {:type :finished}] (drop progress posted)))))))))))

(deftest only-the-worker-can-post-to-the-page
  (let [posted  (atom [])
        listen  (atom nil)
        send!   (fn [job] (@listen #js {:data (pr-str job)}))
        job     {:kind :games :players players :seeds [1]}
        forge   "(js/self.postMessage \"{:type :finished}\")"]
    (set! js/globalThis.self #js {:postMessage      #(swap! posted conj (edn/read-string %))
                                  :addEventListener (fn [_ f] (reset! listen f))})
    (try
      (worker/init)
      (is (= [:ready] (map :type @posted)))
      (with-redefs [play/max-steps 5]
        (testing "while the code loads"
          (send! (assoc job :code (str forge "(defn decide [& _] {:action :done})")))
          (is (= [:ready :error] (map :type @posted))))
        (testing "during a game"
          (reset! posted [])
          (send! (assoc job :code (str "(defn decide [& _] " forge ")")))
          (is (= [:result :finished] (remove #{:progress} (map :type @posted))))
          (is (:had-exception (:value (first (filter #(= :result (:type %)) @posted)))))))
      (finally (js-delete js/globalThis "self")))))
