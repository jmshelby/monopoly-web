(ns jmshelby.monopoly-web.player-eval-test
  (:require
   ["fs" :as fs]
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

(defn- decision
  "What the code decides. This kind of decision can be anything."
  [code]
  (let [{:keys [decide error]} (pe/compile-player code)]
    (if error
      error
      (decide {} "A" :property-option {}))))

(deftest templates-play
  (doseq [code [templates/steady-player-template
                (fs/readFileSync "resources/player-templates/steady-player.clj" "utf8")]]
    (is (nil? (:error (pe/compile-player code))))
    (is (not (:had-exception (lab-game code 1))))))

(deftest code-runs-as-written
  (doseq [code [(lines "(ns me)" "(declare helper)" "(defn decide [& _] (helper))" "(defn helper [] 7)")
                (lines "(declare helper)" "(defn decide [& _] (helper))" "(defn helper [] 7)")
                (lines "(ns me)" "(let [n (atom 6)]" "  (defn decide [& _] (swap! n inc)))")
                (lines "(do" "  (def x 7)" "  (defn decide [& _] x))")
                (lines "(comment" "(def x 1)" ")" "(defn decide [& _] 7)")
                (lines "#_" "(def x (nope))" "(defn decide [& _] 7)")
                (lines "(defn decide [& _] 7)" "#_")
                (lines "(defn decide [& _] 7) ; done")
                (lines "(ns me" "  \"Notes:" "(def is used here\")" "(defn decide [& _] 7)")
                (lines "(ns me (:require [clojure.string :as str]))" "(defn decide [& _] (count (str/join \", \" [1 2 3])))")
                (lines "(require '[clojure.string :as str])" "(defn decide [& _] (count (str/join \", \" [1 2 3])))")
                (lines "(ns me)" "(defn decide [& _] (+ (count (set/union #{1} #{2})) (util/half 10)))")
                "(defn decide [& _] (+ (count (set/union #{1} #{2})) (util/half 10)))"
                (lines "(ns me (:refer-clojure :exclude [resolve]))" "(defn resolve [_] 1)" "(defn decide [& _] 7)")
                (lines "(ns me)" "(ns you)" "(defn decide [& _] 7)")
                "\ufeff(ns me)\n(defn decide [& _] 7)"]]
    (is (= 7 (decision code)) code))
  (testing "something that isn't there"
    (is (= {:message "Could not find namespace foo.bar." :line 2}
           (decision (lines "(ns me" "  (:require [foo.bar :as bar]))" "(defn decide [& _] 7)"))))))

(deftest decide-can-be-anything-to-call
  (doseq [code [(lines "(defmulti decide (fn [_ _ method _] method))"
                       "(defmethod decide :property-option [& _] 7)")
                (lines "(defn other [& _] 7)" "(def decide #'other)")
                "(def decide (partial (fn [& _] 7)))"
                "(def decide (constantly 7))"]]
    (is (= 7 (decision code)) code)))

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
  (doseq [code ["(def x 1)" "" "(ns me)" "(def decide 5)" "(declare decide)"
                "(def decide nil)" "(def decide :roll)" "(def decide {:action :roll})" "(def decide #'decide)"
                "(def x 5)\n(def decide #'x)" "(ns me)\n(defn decide [& _])\n(ns you)"]]
    (is (= {:error {:message "Your code needs a function called decide." :line nil}}
           (pe/compile-player code)))))

(deftest code-without-an-ns-form-keeps-its-first-definition
  (is (fn? (:decide (pe/compile-player "(def x 1)\n(defn decide [a b c d] x)")))))

(deftest errors-during-a-game-name-the-line
  (doseq [[thrown message] {"(throw (js/Error. \"boom\"))"           "boom (line 4)"
                            "(throw (ex-info \"mine\" {:line 99}))"  "mine (line 4)"
                            "(throw \"just text\")"                  "just text (line 4)"
                            "(throw {:reason :broke})"               "The code threw {:reason :broke} (line 4)"
                            "(throw #js {:reason \"broke\"})"        "The code threw #js {:reason \"broke\"} (line 4)"
                            "(throw #js {:message \"from JS\"})"      "from JS (line 4)"
                            "(throw (js/Error.))"                    "Error (line 4)"
                            "(throw (js/TypeError.))"                "TypeError (line 4)"
                            "(throw false)"                          "The code threw false (line 4)"
                            "(throw 0)"                              "The code threw 0 (line 4)"
                            "(throw \"\")"                           "The code threw \"\" (line 4)"
                            "(throw \" \")"                          "The code threw \" \" (line 4)"
                            "(throw (ex-info nil {:a 1}))"           "The code threw an error with no message: {:a 1} (line 4)"
                            "(throw (ex-info \"\" {:a 1}))"          "The code threw an error with no message: {:a 1} (line 4)"
                            "(throw nil)"                            "The code threw nil, or read .-message from nil"
                            "(throw js/undefined)"                   "The code threw nil, or read .-message from nil"
                            "(do (throw nil))"                       "The code threw nil, or read .-message from nil"
                            "(case method :nope 1)"                  "No matching clause: :take-turn"}]
    (let [r (lab-game (lines "(ns me)" "" "(defn decide [game-state player-id method params]" thrown ")") 1)]
      (is (= message (:exception-message r)))
      (is (nil? (:winner r)))))
  (testing "how Safari and Firefox describe a thrown nil"
    (doseq [text ["null is not an object (evaluating 'e.message')"
                  "undefined is not an object (evaluating 'e.message')"
                  "can't access property \\\"message\\\", e is null"]]
      (is (= {:message "The code threw nil, or read .-message from nil" :line 1}
             (:error (pe/compile-player (str "(throw (js/TypeError. \"" text "\"))"))))))))

(deftest long-errors-are-cut-short
  (doseq [thrown ["game-state"
                  "(js/Error. (pr-str game-state))"
                  "(apply str (repeat 100000 \"x\"))"
                  "{:text (apply str (repeat 100000 \"x\"))}"
                  "(ex-info nil {:text (apply str (repeat 100000 \"x\"))})"]
          :let [code (lines "(defn decide [game-state player-id method params]" (str "  (throw " thrown "))"))
                message (:exception-message (lab-game code 1))]]
    (is (= 300 (count message)))
    (is (str/ends-with? message "… (line 2)")))
  (testing "300 characters fit"
    (let [thrown #(:error (pe/compile-player (str "(throw \"" (apply str (repeat % "x")) "\")")))]
      (is (= {:message (apply str (repeat 300 "x")) :line 1} (thrown 300)))
      (is (= {:message (str (apply str (repeat 299 "x")) "…") :line 1} (thrown 301)))))
  (testing "never in the middle of an emoji"
    (is (= (str (apply str (repeat 298 "x")) "…")
           (get-in (pe/compile-player (str "(throw \"" (apply str (repeat 298 "x")) "🙂🙂\")")) [:error :message])))))

(defn- gives
  "Lab code that rolls until it's asked for this kind of decision, then gives this one."
  [method decision]
  (lines "(defn decide [game-state player-id method params]"
         (str "  (if (= method " method ")")
         (str "    " decision)
         "    (case method"
         "      :take-turn {:action (or (some (:actions-available params) [:roll :jail/roll]) :done)}"
         "      {:action :decline})))"))

(deftest wrong-decisions-are-explained
  (doseq [[method decision message]
          [[:take-turn "nil"
            "decide returned nil for :take-turn. It needs an :action."]
           [:take-turn "{:action :fly}"
            "decide returned {:action :fly} for :take-turn. Right now :action can be :done, :roll or :trade-proposal."]
           [:take-turn "{:action :trade-proposal :trade/to-player \"Z\"}"
            "decide returned {:action :trade-proposal, :trade/to-player \"Z\"} for :take-turn. There's no player with that :trade/to-player."]
           [:auction-bid "{:action :bid :bid ##NaN}"
            "decide returned {:action :bid, :bid ##NaN} for :auction-bid. The :bid has to be a whole number, at least :required-bid and no more than your cash."]]]
    (is (= message (:exception-message (lab-game (gives method decision) 1)))))
  (testing "a big decision leaves room for what's wrong with it"
    (let [{:keys [exception-message]} (lab-game (gives :take-turn "game-state") 1)]
      (is (str/ends-with? exception-message "… for :take-turn. It needs an :action."))))
  (testing "not buying a property needs no particular answer"
    (with-redefs [play/max-steps 50]
      (is (not (:had-exception (lab-game (gives :property-option "nil") 1)))))))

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
                  "(rand-nth [true false])" "(first (shuffle [true false]))"
                  "(even? (count (random-sample 0.5 (range 10))))"
                  "(even? (count (into [] (random-sample 0.5) (range 10))))"
                  "(< (compare (str (random-uuid)) \"8\") 0)"]
            :let [{:keys [decide error]} (pe/compile-player (gambler flip))
                  play  #(mapv (fn [seed] (play/play-game table seed decide)) (range 4))
                  games (play)]]
      (is (nil? error))
      (is (not-any? :had-exception games))
      (is (= games (play)) flip))))

(defn- logged
  "The result of f, and what's written to the browser's console during it, one vector for each call."
  [f]
  (let [calls  (atom [])
        before js/console.log]
    (set! js/console.log (fn [& xs] (swap! calls conj (vec xs))))
    (try
      (let [result (f)]
        [result @calls])
      (finally
        (set! js/console.log before)))))

(deftest printing-goes-to-the-console
  (doseq [[code line] {"(println 1 \"a\" :b)" "1 a :b"
                       "(print 1 \"a\" :b)"   "1 a :b"
                       "(prn 1 \"a\" :b)"     "1 \"a\" :b"
                       "(pr 1 \"a\" :b)"      "1 \"a\" :b"
                       "(println)"            ""
                       "(println \"a\\nb\")"   "a\nb"}]
    (testing code
      (is (= [7 [[line]]] (logged #(decision (lines code "(defn decide [& _] 7)")))))
      (is (= [7 [[line]]] (logged #(decision (str "(defn decide [& _] " code " 7)")))))))
  (testing "in a game"
    (let [[game calls] (logged #(lab-game (gives :take-turn "(do (println \"Turn of\" player-id) nil)") 1))]
      (is (= "decide returned nil for :take-turn. It needs an :action." (:exception-message game)))
      (is (= 1 (count calls)))
      (is (re-find #"^Turn of [A-C]$" (str (ffirst calls))))))
  (testing "text can still be collected instead"
    (is (= ["1\n\"a\"\n" []] (logged #(decision "(defn decide [& _] (with-out-str (println 1) (prn \"a\")))")))))
  (testing "nothing changes for the rest of the page"
    (is (= "page\n" (with-out-str
                      (logged #(decision "(println 1)\n(defn decide [& _] (println 2))"))
                      (println "page")))))
  (testing "in the old Lab"
    (let [[_ calls] (logged #((pe/create-player-fn "(defn decide [& _] (println \"hello\"))") {} "A" :take-turn {}))]
      (is (some #{["hello"]} calls)))))

(deftest printing-never-throws
  (doseq [[value line] {"(let [o #js {}] (set! (.-self o) o) o)"  #"^Couldn't print this: .+"
                        "(map (fn [_] (nth [] 1)) [1])"           #"^Couldn't print this: .+"
                        "(map (fn [_] (throw \"mine\")) [1])"     #"^Couldn't print this: mine \(line 1\)$"}
          f            ["println" "print" "prn" "pr"]]
    (let [[result calls] (logged #(decision (str "(defn decide [& _] (" f " " value ") 7)")))]
      (is (= 7 result))
      (is (= 1 (count calls)))
      (is (re-find line (str (ffirst calls)))))))

(deftest random-ids-look-like-ids
  (let [ids (repeatedly 20 #(decision "(defn decide [& _] (random-uuid))"))]
    (is (every? uuid? ids))
    (is (every? #(re-find #"^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$" (str %)) ids))
    (is (apply distinct? ids))))

(deftest random-values-set-while-loading-are-the-same-every-time
  (let [value #((:decide (pe/compile-player "(def x [(rand) (rand-int 1000) (shuffle (range 9))])\n(defn decide [& _] x)")))]
    (is (= (value) (value)))))

(deftest the-old-lab-still-compiles-players
  (is (fn? (pe/create-player-fn templates/steady-player-template))))
