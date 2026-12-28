(ns jmshelby.monopoly-web.labels
  "Readable names for squares, properties and color groups, and wording that
  screens share."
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

(defn group-label [group]
  (if (= :purple group)
    "pink" ; as it is on the board
    (str/replace (name group) "-" " ")))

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

(defn how-tough
  "A strategy's difficulty, in words that say what's difficult."
  [difficulty]
  (case difficulty
    :easy   "Easy to beat"
    :medium "Fairly hard to beat"
    :hard   "Hard to beat"
    (str/capitalize (name difficulty))))

(defn number
  ([x] (number x 2))
  ([x max-decimals]
   (.toLocaleString x "en-US" #js {:maximumFractionDigits max-decimals})))

(defn money
  "\"$1,100\", or \"$248.50\" when there are cents."
  [amount]
  (str "$" (-> (.toLocaleString amount "en-US" #js {:minimumFractionDigits 2 :maximumFractionDigits 2})
               (str/replace #"\.00$" ""))))

(defn with-unit
  ([text word] (with-unit text word (str word "s")))
  ([text word plural]
   (str text " " (if (= "1" text) word plural))))

(defn counted
  ([n word] (with-unit (number n) word))
  ([n word plural] (with-unit (number n) word plural)))

(defn join-names [names]
  (if (next names)
    (str (str/join ", " (butlast names)) " and " (last names))
    (first names)))
