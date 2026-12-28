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
    (is (str/includes? html "Seats and first turn are random every game, so nobody gets a lasting edge."))
    (is (= [["false" "25"] ["false" "50"] ["true" "100"] ["false" "250"] ["false" "500"] ["false" "750"]]
           (map rest (re-seq #"aria-pressed=\"(\w+)\"[^>]*>(\d+)<" html))))
    (is (re-find #"<button[^>]*>Run 100 games" html))
    (is (not (re-find #"Big runs|Goes first" html))))
  (testing "big runs come with a warning"
    (dispatch [::events/set-games 250])
    (is (not (str/includes? (screen) "Big runs")))
    (doseq [games [500 750]]
      (dispatch [::events/set-games games])
      (is (str/includes? (screen) "Big runs can take 10 minutes or more, and longer on a phone."))
      (is (str/includes? (screen) (str "Run " games " games")))))
  (testing "a name that can't be used blocks the run"
    (is (not (re-find #"<button[^>]*disabled=\"\"[^>]*>Run" (screen))))
    (dispatch [::events/table-rename "a" ""])
    (is (re-find #"<button[^>]*disabled=\"\"[^>]*>Run" (screen)))))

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
    (is (str/includes? html "Nina won 50% of the games so far"))
    (is (= ["Stop"] (buttons html)))
    (is (str/includes? html "<details>"))
    (testing "the bars don't change places"
      (is (= ["Leo" "Maya" "Nina"] (all #"<span>(\w+)<small>" html))))))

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
    (is (= ["By strategy" "Does going first help?" "Game length" "Auctions" "Unfinished games" "Speed"]
           (all #"<summary>(.*?)</summary>" html)))
    (is (str/includes? html "Curious how a game between these three plays out?"))))

(deftest the-headline-changes-in-place
  (let [headline #(second (re-find #"<h2[^>]*><span>(.*?)</span>" (screen)))
        room     #(second (re-find #"data-longest=\"(.*?)\"" (screen)))]
    (doseq [[winners text] [[["a"] "Leo won 100% of the games so far"]
                            [["a" "c"] "Leo and Nina are tied on 50% so far"]
                            [["a" "b" "c"] "No clear leader so far"]
                            [[nil] "No game finished with a winner so far"]]]
      (apply run winners)
      (is (= text (headline)))
      (is (= "Maya and Nina are tied on 50% so far" (room))))))

(deftest without-a-winner-yet
  (run nil)
  (is (re-find #"<b>–</b><span[^>]*>turns in a typical game" (screen))))

(deftest what-the-line-and-the-gaps-mean
  (doseq [[strategies text]
          [[[:shark :steady] "The white line marks 50%, an even share for two players."]
           [[:shark :shark]
            "The white line marks 50%, an even share for two players. Leo and Maya play the same way, so the gap between them is mostly luck."]
           [[:shark :steady :shark]
            "The white line marks 33%, an even share for three players. Leo and Nina play the same way, so the gap between them is mostly luck."]
           [[:shark :shark :shark]
            "The white line marks 33%, an even share for three players. Leo, Maya and Nina play the same way, so the gaps between them are mostly luck."]]]
    (dispatch [::events/initialize-db (mapv #(assoc %1 :strategy %2) players strategies)])
    (run "a")
    (is (str/includes? (screen) text)))
  (testing "different settings aren't the same way"
    (dispatch [::events/initialize-db players])
    (run "a")
    (is (str/includes? (screen) "mostly luck"))
    (swap! app-db assoc-in [:showdown :players 0 :settings] {:reserve 100})
    (is (not (str/includes? (screen) "mostly luck")))))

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
      (is (not (re-find #"class=\"win|class=\"figs|<details" html))))))
