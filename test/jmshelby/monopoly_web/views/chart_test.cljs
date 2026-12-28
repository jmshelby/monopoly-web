(ns jmshelby.monopoly-web.views.chart-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.string :as str]
   [jmshelby.monopoly-web.test-helpers :refer [all render]]
   [jmshelby.monopoly-web.views.chart :as chart]))

(def ^:private players
  [{:id "a" :name "Leo" :color 1} {:id "b" :name "Maya" :color 0}])

(def ^:private frames
  [{:worth [1500 1500] :out #{}}
   {:worth [1000 1900] :out #{}}
   {:worth [0 2900] :out #{0}}
   {:worth [0 7400] :out #{0}}])

(defn- draw [frame & [frames']]
  (render [chart/net-worth {:frames (or frames' frames) :players players :frame frame}]))

(defn- lines
  "The points of each player's line, as [[x y]] from 0 to 1000."
  [html]
  (for [points (all #"<polyline[^>]* points=\"(.*?)\"" html)]
    (for [point (str/split points #" ")]
      (mapv js/parseFloat (str/split point #",")))))

(defn- amounts [html]
  (all #">(\$[^<]*)<" html))

(deftest a-line-for-each-player
  (let [html (draw 1)]
    (is (= ["var(--p1)" "var(--p0)"] (all #"<polyline[^>]* stroke=\"(.*?)\"" html)))
    (is (= [2 2] (map count (lines html))))
    (testing "higher up for more"
      (let [[[[_ leo-start] [_ leo-end]] [_ [_ maya-end]]] (lines html)]
        (is (< maya-end leo-start leo-end))))))

(deftest a-line-ends-where-its-player-goes-bankrupt
  (let [[leo maya] (lines (draw 3))]
    (is (= [3 4] [(count leo) (count maya)]))
    (is (= 1000 (second (last leo))))))

(deftest nothing-shows-what-is-still-to-come
  (doseq [frame (range (count frames))]
    (is (= (draw frame (subvec frames 0 (inc frame)))
           (draw frame))))
  (testing "neither in the amounts beside it"
    (is (= ["$500" "$1k" "$1.5k" "$2k"] (amounts (draw 1))))
    (is (= ["$2k" "$4k" "$6k" "$8k"] (amounts (draw 3)))))
  (testing "nor in its length"
    (is (str/includes? (draw 1) "Turn 30"))
    (let [long-game (vec (repeat 500 (first frames)))]
      (is (str/includes? (draw 99 long-game) "Turn 100"))
      (is (= 1000 (first (last (first (lines (draw 99 long-game))))))))))

(deftest every-amount-fits
  (doseq [worth [1 500 1500 2001 4100 8000 8001 19000 73000 412000]
          :let [html (draw 0 [{:worth [worth 0] :out #{}}])]]
    (is (<= 1 (count (amounts html)) 4) worth)
    (is (every? (fn [[_ y]] (<= 0 y 1000)) (apply concat (lines html))) worth)))
