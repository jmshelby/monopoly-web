(ns jmshelby.monopoly-web.player-eval-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.string :as str]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.player-eval :as pe]
   [jmshelby.monopoly-web.player-templates :as templates]))

(def table
  [{:id "you" :name "You" :color 0 :strategy :custom :settings {}}
   {:id "m" :name "Maya" :color 1 :strategy :steady :settings {}}
   {:id "n" :name "Nina" :color 2 :strategy :cautious :settings {}}])

(defn- lab-game [code seed]
  (play/play-game table seed (:decide (pe/compile-player code))))

(defn- lines [& ls] (str/join "\n" ls))

(deftest starter-player-compiles
  (is (fn? (:decide (pe/compile-player templates/steady-player-template))))
  (with-redefs [play/max-steps 200]
    (is (not (:had-exception (lab-game templates/steady-player-template 1))))))

(deftest problems-in-the-code
  (is (= 4 (get-in (pe/compile-player "(ns me)\n\n(def x 1)\n(defn decide [a b c d] (nope))") [:error :line])))
  (is (= {:error {:message "Could not resolve symbol: nope" :line 9}}
         (pe/compile-player (lines "(ns me"
                                   "  (:require [clojure.set :as set]"
                                   "            [jmshelby.monopoly.util :as util]))"
                                   ""
                                   ";; My player"
                                   ""
                                   "(def x 1)"
                                   "(defn decide [a b c d]"
                                   "  (nope))"))))
  (testing "a bracket that's never closed is where it was opened, not the end of the file"
    (is (= 3 (get-in (pe/compile-player (lines "(ns me)" "" "(defn decide [a b c d]" "  (+ 1 2)" "" "(def y 1)" ""))
                     [:error :line]))))
  (testing "a bracket too many has nowhere it was opened"
    (is (= 2 (get-in (pe/compile-player (lines "(def x 1)" "(def y 2))")) [:error :line]))))
  (testing "thrown while the code loads"
    (is (= {:error {:message "too early" :line 2}}
           (pe/compile-player (lines "(def x 1)" "(throw \"too early\")"))))))

(deftest decide-is-needed
  (doseq [code ["(def x 1)" "" "(ns me)" "(def decide 5)" "(declare decide)"]]
    (is (= {:error {:message "Your code needs a function called decide." :line nil}}
           (pe/compile-player code)))))

(deftest code-without-an-ns-form-keeps-its-first-definition
  (is (fn? (:decide (pe/compile-player "(def x 1)\n(defn decide [a b c d] x)")))))

(deftest errors-during-a-game-name-the-line
  (doseq [[thrown message] {"(throw (js/Error. \"boom\"))"           "boom (line 4)"
                            "(throw (ex-info \"mine\" {:line 99}))"  "mine (line 4)"
                            "(throw \"just text\")"                  "just text (line 4)"
                            "(throw {:reason :broke})"               "{:reason :broke} (line 4)"
                            "(throw #js {:reason \"broke\"})"        "#js {:reason \"broke\"} (line 4)"
                            "(throw (js/Error.))"                    "Error (line 4)"
                            "(case method :nope 1)"                  "No matching clause: :take-turn"}]
    (let [r (lab-game (lines "(ns me)" "" "(defn decide [game-state player-id method params]" thrown ")") 1)]
      (is (= message (:exception-message r)))
      (is (nil? (:winner r)))))
  (testing "a big thrown value is cut short"
    (let [r (lab-game "(defn decide [game-state player-id method params]\n  (throw game-state))" 1)]
      (is (re-find #"\(line 2\)$" (:exception-message r)))
      (is (< (count (:exception-message r)) 1000)))))

(deftest errors-in-lazy-parts-of-a-decision-name-the-line
  (let [{:keys [decide]} (pe/compile-player (lines "(defn check [x]"
                                                   "  (throw \"bad property\"))"
                                                   "(defn decide [a b c d]"
                                                   "  {:action :sell-house :property-name (map check [1])})"))]
    (is (thrown-with-msg? js/Error #"^bad property \(line 2\)$" (decide {} "A" :take-turn {})))))

(defn- gambler
  "Lab code that buys a property when this expression says so."
  [flip]
  (str "(defn decide [game-state player-id method params]
  (case method
    :take-turn       {:action (or (some (:actions-available params) [:roll :jail/roll]) :done)}
    :property-option {:action (if " flip " :buy :decline)}
    {:action :decline}))"))

(deftest random-lab-code-repeats-from-a-seed
  (with-redefs [play/max-steps 100]
    (doseq [flip ["(< (rand) 0.5)" "(< (rand 10) 5)" "(zero? (rand-int 2))"
                  "(rand-nth [true false])" "(first (shuffle [true false]))"]
            :let [{:keys [decide error]} (pe/compile-player (gambler flip))
                  play  #(mapv (fn [seed] (play/play-game table seed decide)) (range 4))
                  games (play)]]
      (is (nil? error))
      (is (not-any? :had-exception games))
      (is (= games (play)) flip))))

(deftest random-values-set-while-loading-are-the-same-every-time
  (let [value #((:decide (pe/compile-player "(def x [(rand) (rand-int 1000) (shuffle (range 9))])\n(defn decide [& _] x)")))]
    (is (= (value) (value)))))

(deftest the-old-lab-still-compiles-players
  (is (fn? (pe/create-player-fn templates/steady-player-template))))
