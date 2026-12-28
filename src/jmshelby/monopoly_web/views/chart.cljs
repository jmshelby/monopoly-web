(ns jmshelby.monopoly-web.views.chart
  "The chart that goes along with a watched game. It knows nothing of what's
  still to come: its amounts and its length are those of the game so far."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly-web.labels :as labels]
   [jmshelby.monopoly-web.views.parts :as parts]))

(def ^:private shortest
  "Turns that always fit, so the first ones aren't stretched across the chart."
  30)

(defn- step
  "The amount from one gridline to the next, with four of them at most."
  [highest]
  (first (for [scale (iterate #(* 10 %) 100)
               size  [1 2 5]
               :let  [step (* scale size)]
               :when (<= highest (* 4 step))]
           step)))

(defn- short-money [amount]
  (if (< amount 1000)
    (str "$" amount)
    (str "$" (labels/number (/ amount 1000)) "k")))

(defn- until-out
  "The frames up to the one where a player goes bankrupt."
  [frames seat]
  (let [still-in (count (take-while #(not (contains? (:out %) seat)) frames))]
    (take (inc still-in) frames)))

(defn- points
  "In a picture of 1000 by 1000."
  [frames seat turns top]
  (str/join " " (map-indexed
                 (fn [index {:keys [worth]}]
                   (str (js/Math.round (/ (* 1000 index) (dec turns))) ","
                        (js/Math.round (* 1000 (- 1 (/ (nth worth seat) top))))))
                 (until-out frames seat))))

(defn net-worth
  "Everyone's net worth, up to and including a frame of a recording."
  [{:keys [frames players frame]}]
  (let [frames  (subvec frames 0 (inc frame))
        turns   (max shortest (count frames))
        highest (reduce max 1 (mapcat :worth frames))
        step    (step highest)
        top     (* step (js/Math.ceil (/ highest step)))]
    [:div.chart {:role "img" :aria-label "A chart of everyone's net worth so far"}
     [:div.plot
      (for [amount (range step (inc top) step)]
        ^{:key amount}
        [:span {:style {:bottom (str (/ (* 100 amount) top) "%")}} (short-money amount)])
      ;; Stretched to the size of the chart, but not its lines
      [:svg {:viewBox "0 0 1000 1000" :preserveAspectRatio "none"}
       (for [[seat {:keys [id color]}] (map-indexed vector players)]
         ^{:key id}
         [:polyline {:points          (points frames seat turns top)
                     :fill            "none"
                     :stroke          (parts/seat-color color)
                     :stroke-width    3
                     :stroke-linejoin "round"
                     :stroke-linecap  "round"
                     :vector-effect   "non-scaling-stroke"}])]]
     [:span "Turn 1"]
     [:span "Turn " turns]]))
