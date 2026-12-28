(ns jmshelby.monopoly-web.views.showdown-test
  (:require
   [cljs.test :refer [deftest is testing use-fixtures]]
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [re-frame.db :refer [app-db]]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.test-helpers :refer [all render stubbed-effects wins]]
   [jmshelby.monopoly-web.views.showdown :as showdown]))

(def ^:private players
  [{:id "a" :name "Leo" :color 1 :strategy :shark :settings {}}
   {:id "b" :name "Maya" :color 0 :strategy :shark :settings {}}
   {:id "c" :name "Nina" :color 5 :strategy :steady :settings {}}])

(def ^:private dispatch re-frame/dispatch-sync)

(use-fixtures :each
  stubbed-effects
  {:before #(dispatch [::events/initialize-db players])})

(defn- screen []
  (render [showdown/showdown]))

(defn- title [html]
  (second (re-find #"<h1[^>]*>(.*?)</h1>" html)))

(defn- buttons [html]
  (all #"<button[^>]*>([^<]*)" html))

(defn- run
  "Starts a showdown with a win for each of these players."
  [& winners]
  (dispatch [::events/start-showdown])
  (dispatch [::events/run-results (get-in @app-db [:run :id]) (apply wins winners)]))

(defn- end [status & [message]]
  (dispatch [::events/run-ended (get-in @app-db [:run :id]) {:status status :message message}]))

(deftest setting-up
  (let [html (screen)]
    (is (= "Set up a showdown" (title html)))
    (is (re-find #"computer players" html))
    (is (re-find #"strategy for each: how it buys, builds and trades" html))
    (is (str/includes? html "Seats and first turn are random every game, so nobody gets a lasting edge."))
    (is (= [["false" "25"] ["true" "100"] ["false" "250"] ["false" "1,000"]
            ["false" "2,500"] ["false" "5,000"] ["false" "10,000"]]
           (map rest (re-seq #"aria-pressed=\"(\w+)\"[^>]*>([\d,]+)<" html))))
    (is (re-find #"<button[^>]*>Run 100 games" html))
    (is (not (re-find #"Goes first" html))))
  (testing "any of the big runs can be picked"
    (dispatch [::events/set-games 250])
    (is (not (str/includes? (screen) "Big runs")))
    (doseq [[games text] {1000 "1,000", 10000 "10,000"}]
      (dispatch [::events/set-games games])
      (is (str/includes? (screen) (str "Run " text " games")))))
  (testing "a name that can't be used blocks the run"
    (is (not (re-find #"<button[^>]*disabled=\"\"[^>]*>Run|another name" (screen))))
    (dispatch [::events/type-name "a" "Nina"])
    (is (re-find #"<button[^>]*disabled=\"\"[^>]*>Run" (screen)))
    (testing "and the button says why"
      (is (re-find #"aria-describedby=\"names-to-fix\"" (screen)))
      (is (re-find #"id=\"names-to-fix\"[^>]*>Player 1 needs another name first\.<" (screen)))
      (dispatch [::events/use-names])
      (dispatch [::events/type-name "c" ""])
      (is (re-find #">Players 1 and 3 need other names first\.<" (screen))))))

(deftest while-it-runs
  (run)
  (let [html (screen)]
    (is (= "Running 100 games" (title html)))
    (is (str/includes? html "0 done"))
    (is (= ["Stop"] (buttons html)))
    (is (not (re-find #"class=\"win|<details" html))))
  (run "c" nil "c" "a")
  (let [html (screen)]
    (is (= "Running 100 games" (title html)))
    (is (str/includes? html "4 done"))
    (is (re-find #"width:4%" html))
    (is (str/includes? html "Nina won 50% of the games"))
    (is (= ["Stop"] (buttons html)))
    (is (= ["By strategy" "Does going first help?" "Game length" "Auctions" "Building shortages" "More numbers"]
           (all #"<summary>(.*?)</summary>" html)))
    (testing "the bars don't change places"
      (is (= ["Leo" "Maya" "Nina"] (all #"<span>(\w+)<small>" html))))))

(deftest time-and-speed
  (let [speed (fn [] (second (re-find #"<p class=\"[^\"]*pace[^\"]*\">(.*?)</p>" (screen))))
        run-for (fn [ms & winners]
                  (dispatch [::events/start-showdown])
                  (swap! app-db update-in [:showdown :started-at] - ms)
                  (dispatch [::events/run-results (get-in @app-db [:run :id]) (apply wins winners)]))]
    (run)
    (is (= "0 done" (speed)))
    (run-for 2000 "a" "b" "a")
    (is (re-find #"^3 done · 2 seconds · 1.5 games a second$" (speed)))
    (testing "stay when the run is over, without the time since the last game"
      (swap! app-db update-in [:showdown :started-at] - 60000)
      (end :stopped)
      (is (= "3 games in 2 seconds · 1.5 games a second" (speed)))
      (is (< 1.9 (get-in @app-db [:showdown :stats :duration-seconds]) 2.1)))
    (testing "but not when no game was finished"
      (dispatch [::events/start-showdown])
      (end :stopped)
      (is (nil? (speed))))))

(deftest when-its-done
  (run "c" nil "c" "a")
  (end :done)
  (let [html (screen)]
    (is (= "Nina won 50% of the games" (title html)))
    (is (= ["Run it again" "Change players" "Watch one game"] (buttons html)))
    (is (not (re-find #"so far|done|class=\"message|Stop" html)))
    (is (= ["Nina" "Leo" "Maya"] (all #"<span>(\w+)<small>" html)))
    (is (= [["4" "games played"] ["3" "had a winner"] ["120" "turns in a typical game"] ["3" "auctions per game"]]
           (map rest (re-seq #"<b>([^<]*)</b><span[^>]*>([^<]*)</span>" html))))
    (is (= ["By strategy" "Does going first help?" "Game length" "Auctions" "Unfinished games" "More numbers"]
           (all #"<summary>(.*?)</summary>" html)))
    (is (str/includes? html "Small differences are luck."))
    (is (str/includes? html "Curious how a game between these three plays out?"))))

(defn- rooms
  "What's written in each place that keeps its height, and the texts it has room for."
  []
  (for [[_ hidden shown] (re-seq #"class=\"[^\"]*steady[^\"]*\">((?:<i [^>]*></i>)*)<span>(.*?)</span>" (screen))]
    {:shown shown :room (set (all #"data-text=\"(.*?)\"" hidden))}))

(deftest text-changes-in-place-while-games-run
  (doseq [[winners headline no-winner line]
          [[["a"] "Leo won 100% of the games so far"
            "Every game so far had a winner."
            "The white line marks 33%, an even share for three players."]
           [["a" "c"] "Leo and Nina are tied on 50% so far"
            "Every game so far had a winner."
            "The white line marks 33%, an even share for three players."]
           [["a" "b" "c" nil] "No clear leader so far"
            "1 of the 4 games had no winner. It went on too long and was stopped."
            "The white line marks 25%, an even share of the rest for three players."]
           [[nil] "No game finished with a winner so far"
            "The game had no winner. It went on too long and was stopped."
            ""]]]
    (apply run winners)
    (let [[shown-headline shown-no-winner shown-line] (map :shown (rooms))]
      (is (= [headline no-winner] [shown-headline shown-no-winner]))
      (is (str/starts-with? shown-line line))))
  (testing "with room for everything they can say"
    (let [[headlines no-winner line] (map :room (rooms))]
      (is (= #{"Leo won 100% of the games so far" "Maya won 100% of the games so far" "Nina won 100% of the games so far"
               "Leo and Maya are tied on 50% so far" "Leo and Nina are tied on 50% so far" "Maya and Nina are tied on 50% so far"
               "No clear leader so far" "No game finished with a winner so far"}
             headlines))
      (is (= #{"Every game so far had a winner."
               "None of the 100 games had a winner. They went on too long and were stopped."
               "99 of the 100 games had no winner. They went on too long and were stopped."
               "99 of the 100 games had no winner. They went on too long or were ended by an error."}
             no-winner))
      (is (every? #(str/ends-with? % "Leo and Maya play the same way, so any gap between them is mostly luck.") line))
      (is (= 2 (count line)))))
  (testing "including more than 99% in a long run"
    (dispatch [::events/set-games 250])
    (run "a")
    (is (contains? (:room (first (rooms))) "Leo won more than 99% of the games so far"))))

(deftest hardly-any-winners
  (dispatch [::events/set-games 250])
  (apply run "a" (repeat 120 nil))
  (let [[headline _ line] (map :shown (rooms))]
    (is (= "No clear leader so far" headline))
    (is (str/starts-with? line "The white line marks &lt;1%, an even share of the rest"))))

(deftest key-numbers
  (let [figures #(map rest (re-seq #"<b>([^<]*)</b><span[^>]*>([^<]*)</span>" (screen)))]
    (testing "count every game"
      (run "a" nil nil)
      (is (= [["3" "games played"] ["1" "had a winner"] ["700" "turns in a typical game"] ["3" "auctions per game"]]
             (figures))))
    (testing "of which there can be one"
      (run "a")
      (is (= ["1" "game played"] (first (figures))))
      (is (= ["1" "had a winner"] (second (figures)))))
    (testing "or an average of one"
      (dispatch [::events/start-showdown])
      (dispatch [::events/run-results (get-in @app-db [:run :id])
                 (map #(assoc % :auction-initiated-count 1) (wins "a"))])
      (is (= ["1" "auction per game"] (last (figures)))))))

(deftest what-the-line-and-the-gaps-mean
  (doseq [[strategies winners text]
          [[[:shark :steady] ["a"] "The white line marks 50%, an even share for two players."]
           [[:shark :steady] ["a" nil "b" nil]
            "2 of the 4 games had no winner. They went on too long and were stopped.</p><p class=\"dim sm\">The white line marks 25%, an even share of the rest for two players."]
           [[:shark :shark] ["a"]
            "The white line marks 50%, an even share for two players. Leo and Maya play the same way, so any gap between them is mostly luck."]
           [[:shark :steady :shark] ["a"]
            "The white line marks 33%, an even share for three players. Leo and Nina play the same way, so any gap between them is mostly luck."]
           [[:shark :shark :shark] ["a"]
            "The white line marks 33%, an even share for three players. Leo, Maya and Nina play the same way, so any gap between them is mostly luck."]]]
    (dispatch [::events/initialize-db (mapv #(assoc %1 :strategy %2) players strategies)])
    (apply run winners)
    (end :done)
    (is (str/includes? (screen) text)))
  (testing "different settings aren't the same way"
    (dispatch [::events/initialize-db players])
    (run "a")
    (end :done)
    (is (str/includes? (screen) "mostly luck"))
    (swap! app-db assoc-in [:showdown :players 0 :settings] {:reserve 100})
    (is (not (str/includes? (screen) "mostly luck"))))
  (testing "and there's no line without a winner"
    (dispatch [::events/initialize-db players])
    (run nil)
    (end :done)
    (is (not (re-find #"white line|<em" (screen))))))

(deftest while-players-change
  (is (not (str/includes? (screen) "Back to the results")))
  (run "a")
  (end :done)
  (dispatch [::events/change-players])
  (is (= "Set up a showdown" (title (screen))))
  (is (str/includes? (screen) "Back to the results"))
  (dispatch [::events/back-to-results])
  (is (= "Leo won 100% of the games" (title (screen))))
  (testing "there's nothing to go back to without results"
    (run)
    (end :failed "Couldn't load the games.")
    (dispatch [::events/change-players])
    (is (= "Set up a showdown" (title (screen))))
    (is (not (str/includes? (screen) "Back to the results")))))

(deftest when-its-cut-short
  (run "a" "a")
  (end :stopped)
  (let [html (screen)]
    (is (= "Leo won 100% of the games" (title html)))
    (is (str/includes? html "Stopped after 2 games."))
    (is (= ["Run it again" "Change players" "Watch one game"] (buttons html))))
  (testing "by an error"
    (run "a")
    (end :failed "The run got stuck.")
    (is (= "Leo won 100% of the games" (title (screen))))
    (is (str/includes? (screen) "The run got stuck.")))
  (testing "before there's anything to show"
    (run)
    (end :failed "Couldn't load the games.")
    (let [html (screen)]
      (is (= "No games were finished" (title html)))
      (is (str/includes? html "Couldn&#x27;t load the games."))
      (is (= ["Run it again" "Change players"] (buttons html)))
      (is (not (re-find #"class=\"win|class=\"figs|<details" html)))))
  (testing "by an update of the site"
    (run)
    (dispatch [::events/run-ended (get-in @app-db [:run :id]) {:status :failed :message "Too old." :reload? true}])
    (is (= ["Reload the page" "Change players"] (buttons (screen))))))
