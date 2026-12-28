(ns jmshelby.monopoly-web.views.watch-test
  (:require
   [cljs.test :refer [deftest is testing use-fixtures]]
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [re-frame.db :refer [app-db]]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.test-helpers :refer [all recording render stubbed-effects]]
   [jmshelby.monopoly-web.views.watch :as watch]))

(def ^:private dispatch re-frame/dispatch-sync)

(use-fixtures :each
  stubbed-effects
  {:before #(dispatch [::events/initialize-db (:players recording)])})

(defn- screen []
  (render [watch/watch]))

(defn- buttons [html]
  (all #"<button[^>]*type=\"button\"[^>]*>([^<]+)" html))

(defn- show-game
  "Shows a recording at a frame, paused."
  ([frame] (show-game frame recording))
  ([frame data]
   (dispatch [::events/watch-game])
   (dispatch [::events/run-results (get-in @app-db [:run :id]) [data]])
   (dispatch [::events/seek frame])))

(defn- log-entries [html]
  (map rest (re-seq #"<span>(\d+)</span><span>(.*?)</span>" html)))

(defn- said
  "What's written in the middle of the board."
  [html]
  (second (re-find #"<p[^>]*class=\"say[^\"]*\"[^>]*>(.*?)</p>" html)))

(defn- heard
  "What screen readers are told as it changes."
  [html]
  (second (re-find #"<p[^>]*class=\"unseen\"[^>]*>(.*?)</p>" html)))

(deftest setting-up
  (let [html (screen)]
    (is (str/includes? html "Who’s at the table?"))
    (is (str/includes? html "The top player goes first. Use the arrows to change the order."))
    (is (= "Goes first" (first (all #"class=\"pos\">(.*?)<" html))))
    (is (not (re-find #"(?i)shuffle order|random" html)))
    (is (= "Watch the game" (last (buttons html)))))
  (testing "a name that can't be used blocks the game"
    (is (not (re-find #"<button[^>]*disabled=\"\"[^>]*>Watch the game" (screen))))
    (dispatch [::events/type-name "a" ""])
    (is (re-find #"<button[^>]*disabled=\"\"[^>]*>Watch the game" (screen)))))

(deftest while-the-game-is-played
  (dispatch [::events/watch-game])
  (let [html (screen)]
    (is (re-find #"<h1[^>]*>Playing the game<" html))
    (is (str/includes? html "The whole game is played first, so you can jump to any turn."))
    (is (= ["Stop"] (buttons html)))
    (is (re-find #"<input[^>]*type=\"range\"[^>]*disabled=\"\"" html))
    (is (= ["Leo" "Maya" "Nina"] (all #"<span>(\w+)<small>" html)))))

(deftest a-name-that-cant-be-used
  (is (not (str/includes? (screen) "another name")))
  (dispatch [::events/type-name (get-in @app-db [:table 0 :id]) ""])
  (is (re-find #"<button[^>]*disabled=\"\"[^>]*>Watch the game" (screen)))
  (is (str/includes? (screen) "Player 1 needs another name first.")))

(deftest a-game-that-cant-be-shown
  (dispatch [::events/watch-game])
  (dispatch [::events/run-ended (get-in @app-db [:run :id]) {:status :failed :message "No connection."}])
  (let [html (screen)]
    (is (str/includes? html "There’s no game to watch"))
    (is (str/includes? html "No connection."))
    (is (= ["Try again" "Change players"] (buttons html))))
  (testing "until the page is loaded again"
    (dispatch [::events/watch-game])
    (dispatch [::events/run-ended (get-in @app-db [:run :id]) {:status :failed :message "Too old." :reload? true}])
    (is (= ["Reload the page" "Change players"] (buttons (screen))))))

(deftest in-the-middle-of-a-game
  (show-game 1)
  (let [html (screen)]
    (is (= ["Turn 2" "Maya"] (rest (re-find #"class=\"turn\"[^>]*>(.*?)<small>.*?</i>(.*?)</small>" html))))
    (is (= "Maya rolls 5 and moves to Reading Railroad" (said html)))
    (is (= ["Play" "Normal speed" "Skip to the end"] (take 3 (buttons html))))
    (is (= "Change players" (last (buttons html))))
    (testing "the richest player comes first"
      (is (= [["Maya" "Steady" "$1,500"] ["Nina" "Cautious" "$1,500"] ["Leo" "Shark" "$1,470"]]
             (map rest (re-seq #"<span>(\w+)<small>(\w+)</small></span><i[^>]*></i><span>(.*?)</span>" html))))))
  (testing "a big moment is said before anything else"
    (show-game 2)
    (is (= "Maya goes bankrupt to the bank" (said (screen)))))
  (testing "and who is out comes last"
    (is (= ["Nina" "Leo" "Maya"] (all #"<span>(\w+)<small>" (screen))))
    (is (re-find #"class=\"stand out\".*Maya.*>Out<" (screen)))))

(deftest buttons-while-it-plays
  (show-game 0)
  (dispatch [::events/toggle-play])
  (dispatch [::events/toggle-speed])
  (is (= ["Pause" "Fast speed" "Skip to the end"] (take 3 (buttons (screen))))))

;; ======= No spoilers =========================

(deftest nothing-gives-away-the-ending
  (doseq [frame [0 1 2]
          tab   [:moments :log :numbers]
          heat? [false true]
          :let  [_    (show-game frame)
                 _    (dispatch [::events/set-watch-tab tab])
                 _    (swap! app-db assoc-in [:watch :heat?] heat?)
                 html (screen)
                 later (drop (inc frame) (:frames recording))]]
    (is (not (re-find #"wins|Replay|New game|of 4|Turn 4|To the bank|To Nina" html)))
    (doseq [{:keys [text] :as entry} (:log recording)
            :when (< frame (:frame entry))]
      (is (not (str/includes? html text))))
    (doseq [amount ["5,102" "4,400"]]
      (is (not (str/includes? html amount))))
    (testing "also with another ending"
      (let [so-far (inc (:owners (nth (:frames recording) frame)))]
        (show-game frame (-> recording
                             (assoc :outcome {:status :limit}
                                    :numbers []
                                    :boards  (into (subvec (:boards recording) 0 so-far) (repeat 3 {})))
                             (update :frames #(into (subvec % 0 (inc frame))
                                                    (map (fn [later] (assoc later :worth [9 9 9] :cells [1 1 1])))
                                                    later))))
        (dispatch [::events/set-watch-tab tab])
        (is (= html (screen)))))))

(deftest numbers-wait-for-the-end
  (show-game 2)
  (dispatch [::events/set-watch-tab :numbers])
  (is (str/includes? (screen) "The numbers fill in when the game ends."))
  (dispatch [::events/seek 3])
  (let [html (screen)]
    (is (not (str/includes? html "fill in")))
    (is (= ["The game" "Bankruptcies"] (all #"<h3>(.*?)</h3>" html)))
    (is (= ["4" "To the bank" "To Nina"] (all #"<dd>(.*?)</dd>" html)))))

;; ======= The end =============================

(deftest at-the-end
  (show-game 3)
  (let [html (screen)]
    (is (= "Nina wins with a net worth of $5,102!" (said html)))
    (is (= ["Replay" "New game, same players" "Change players"] (take 3 (buttons html))))
    (is (= 1 (count (filter #{"Change players"} (buttons html)))))
    (is (not (re-find #"Skip to the end|>Play<" html)))))

(deftest other-endings
  (doseq [[outcome text]
          [[{:status :limit :winner nil :message nil}
            "Nobody won. The game went on too long, so it was stopped."]
           [{:status :error :winner nil :message "Index out of bounds"}
            "This game stopped because of an error: Index out of bounds"]
           [{:status :error :winner nil :message ""}
            "This game stopped because of an error."]
           [{:status :error :winner nil :message nil}
            "This game stopped because of an error."]
           [{:status :error :winner nil :message "Everyone went bankrupt"}
            "Everyone went bankrupt, so nobody wins."]]]
    (show-game 3 (assoc recording :outcome outcome))
    (is (= text (said (screen))))
    (is (= ["Replay" "New game, same players" "Change players"] (take 3 (buttons (screen)))))))

;; ======= Heat map ============================

(deftest heat-map-follows-the-game
  (show-game 2)
  (let [counts #(all #"class=\"count\"[^>]*>(\d+)<" (screen))]
    (is (re-find #"<button[^>]*role=\"switch\"[^>]*aria-checked=\"false\"" (screen)))
    (is (= [] (or (seq (counts)) [])))
    (dispatch [::events/toggle-heat-map])
    (is (re-find #"<button[^>]*role=\"switch\"[^>]*aria-checked=\"true\"" (screen)))
    (is (= {3 "2" 5 "1"} (into {} (keep-indexed (fn [i n] (when (not= "0" n) [i n]))) (counts))))
    (dispatch [::events/seek 3])
    (is (= "3" (nth (counts) 3)))
    (dispatch [::events/seek 0])
    (is (= ["1" "0"] ((juxt #(nth % 3) #(nth % 5)) (counts))))))

;; ======= Log =================================

(deftest the-log-so-far
  (show-game 1)
  (is (str/includes? (screen) "Big moments show up here as the game plays."))
  (dispatch [::events/set-watch-tab :log])
  (testing "has the latest entry first"
    (is (= [["2" "Maya rolls 5 and moves to Reading Railroad"]
            ["1" "Leo buys Baltic Ave for $60"]
            ["1" "Leo rolls 3 and moves to Baltic Ave"]]
           (log-entries (screen)))))
  (testing "with those of this turn marked"
    (is (= 1 (count (re-seq #"class=\"now\"" (screen))))))
  (dispatch [::events/seek 2])
  (dispatch [::events/set-watch-tab :moments])
  (is (= [["3" "Maya goes bankrupt to the bank"]] (log-entries (screen)))))

(deftest a-long-log
  (let [entry (fn [i] {:tx (inc i) :frame (quot i 2) :text (str "Entry " i) :moment nil})
        data  (assoc recording
                     :frames (vec (for [i (range 80)] {:tx (* 2 (inc i)) :cells [0 0 0] :cash [1 1 1] :worth [1 1 1] :out #{} :owners 0 :player 0 :headline 0}))
                     :log    (mapv entry (range 160)))]
    (doseq [frame [0 24 25 60 79]]
      (show-game frame data)
      (dispatch [::events/set-watch-tab :log])
      (is (= (for [i (reverse (range (* 2 (inc frame))))] [(str (inc (quot i 2))) (str "Entry " i)])
             (log-entries (screen))))
      (is (= 2 (count (re-seq #"class=\"now\"" (screen))))))))

(deftest a-reader-of-the-log-is-left-in-peace
  (show-game 0)
  (dispatch [::events/set-watch-tab :log])
  (dispatch [::events/toggle-play])
  (dispatch [::events/read-log true])
  (is (not (str/includes? (screen) "Back to the latest")))
  (dispatch [::events/tick])
  (is (= [["1" "Leo buys Baltic Ave for $60"] ["1" "Leo rolls 3 and moves to Baltic Ave"]] (log-entries (screen))))
  (is (str/includes? (screen) "Turn 2"))
  (is (str/includes? (screen) "Back to the latest"))
  (dispatch [::events/read-log false])
  (is (= 3 (count (log-entries (screen)))))
  (is (not (str/includes? (screen) "Back to the latest"))))

;; ======= Screen readers ======================

(deftest screen-readers-hear-turns-only-when-its-paused
  (show-game 0)
  (is (= "Turn 1, Leo. Leo buys Baltic Ave for $60" (heard (screen))))
  (dispatch [::events/toggle-play])
  (is (= "" (heard (screen))))
  (dispatch [::events/tick])
  (is (= "" (heard (screen))))
  (dispatch [::events/toggle-play])
  (is (= "Turn 2, Maya. Maya rolls 5 and moves to Reading Railroad" (heard (screen))))
  (testing "and how it ended"
    (dispatch [::events/seek 3])
    (is (= "Turn 4, Leo. Nina wins with a net worth of $5,102!" (heard (screen))))))
