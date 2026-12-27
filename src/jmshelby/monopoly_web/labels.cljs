(ns jmshelby.monopoly-web.labels
  "Readable names for squares and properties."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly.definitions :as defs]))

(defn- title-case
  "\"st-james-place\" becomes \"St. James Place\"."
  [s]
  (->> (str/split s #"[ -]")
       (map #(case %
               "b&o" "B&O"
               "st"  "St."
               (str/capitalize %)))
       (str/join " ")))

(defn property-label [property]
  (title-case (name property)))

(defn square-label
  "The name of a square on the board, counting from Go as 0."
  [cell-index]
  (let [{:keys [type name]} (get-in defs/board [:cells cell-index])]
    (case type
      :go         "Go"
      :jail       "Jail"
      :free       "Free Parking"
      :go-to-jail "Go to Jail"
      :tax        (if (= 4 cell-index) "Income Tax" "Luxury Tax")
      (property-label name))))

(def ^:private raw-property-name
  (->> (:properties defs/board)
       (map #(str/replace (name (:name %)) "-" "[ -]"))
       (str/join "|")
       (#(re-pattern (str "\\b(?:" % ")\\b")))))

(defn fix-names
  "Text from the engine, with its raw property names (\"new york ave\")
  made readable."
  [text]
  (str/replace text raw-property-name title-case))
