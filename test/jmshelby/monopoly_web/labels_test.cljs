(ns jmshelby.monopoly-web.labels-test
  (:require
   [cljs.test :refer [deftest is]]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly-web.labels :as l]))

(deftest property-labels
  (is (= "Park Place" (l/property-label :park-place)))
  (is (= "Boardwalk" (l/property-label :boardwalk)))
  (is (= "B&O Railroad" (l/property-label :b&o-railroad)))
  (is (= "St. Charles Place" (l/property-label :st-charles-place)))
  (is (= "St. James Place" (l/property-label :st-james-place)))
  (is (= "States Ave" (l/property-label :states-ave))))

(deftest square-labels
  (is (= ["Go" "Mediterranean Ave" "Community Chest" "Baltic Ave" "Income Tax" "Reading Railroad"
          "Oriental Ave" "Chance"]
         (map l/square-label (range 8))))
  (is (= ["Jail" "Free Parking" "Go to Jail" "Luxury Tax" "Boardwalk"]
         (map l/square-label [10 20 30 38 39])))
  (is (every? string? (map l/square-label (range 40)))))

(deftest property-names-in-text
  (is (= "Leo purchases New York Ave for $200" (l/fix-names "Leo purchases new york ave for $200")))
  (is (= "Leo trades B&O Railroad, St. James Place and Boardwalk"
         (l/fix-names "Leo trades b&o railroad, st-james-place and boardwalk")))
  (is (= "Advance to Boardwalk" (l/fix-names "Advance to Boardwalk")))
  (is (= "a boardwalker on park places" (l/fix-names "a boardwalker on park places")))
  (doseq [{:keys [name]} (:properties defs/board)]
    (is (= (l/property-label name) (l/fix-names (cljs.core/name name))))))

(deftest group-labels
  (is (= "light blue" (l/group-label :light-blue)))
  (is (= "red" (l/group-label :red)))
  ;; It's pink on the board. The engine calls it purple
  (is (= "pink" (l/group-label :purple))))

(deftest amounts-and-lists
  (is (= ["$0" "$950" "$1,100"] (map l/money [0 950 1100])))
  (is (= ["$248.50" "$0.05" "$1,100.25"] (map l/money [248.5 0.05 1100.25])))
  (is (= ["$33.33" "$67" "$12" "$0.30"] (map l/money [(/ 100 3) 66.999 12.001 (+ 0.1 0.2)])))
  (is (= ["0 turns" "1 turn" "1,200 turns"] (map #(l/counted % "turn") [0 1 1200])))
  (is (= ["1 property" "2 properties"] (map #(l/counted % "property" "properties") [1 2])))
  (is (= ["Leo" "Leo and Maya" "Leo, Maya and Nina"]
         (map l/join-names [["Leo"] ["Leo" "Maya"] ["Leo" "Maya" "Nina"]]))))
