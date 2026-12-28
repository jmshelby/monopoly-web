(ns jmshelby.monopoly-web.events-test
  (:require
   [cljs.test :refer [deftest is testing use-fixtures]]
   [clojure.edn :as edn]
   [re-frame.core :as re-frame]
   [re-frame.db :refer [app-db]]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.strategies :as strategies]
   [jmshelby.monopoly-web.strategies-test :refer [tunable]]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.test-helpers :refer [effects stubbed-effects subscribed wins]]))

(defn- dispatch
  "Handles the event, and returns the effects it asked for."
  [& event]
  (reset! effects [])
  (re-frame/dispatch-sync (vec event))
  @effects)

(defn- asked-for [effect effects]
  (some (fn [[k value]] (when (= effect k) value)) effects))

(def ^:private leo   {:id "a" :name "Leo" :color 1 :strategy :shark :settings {}})
(def ^:private maya  {:id "b" :name "Maya" :color 0 :strategy :steady :settings {}})
(def ^:private nina  {:id "c" :name "Nina" :color 5 :strategy :cautious :settings {}})

(use-fixtures :each
  stubbed-effects
  {:before #(dispatch ::events/initialize-db [leo maya nina])})

(defn- showdown [] (:showdown @app-db))
(defn- run-id [] (get-in @app-db [:run :id]))
(defn- names [] (mapv :name (:table @app-db)))
(defn- can-run? [] (subscribed ::subs/can-run?))

;; ======= Runs ================================

(re-frame/reg-event-fx
 ::watch
 (fn [{:keys [db]} _]
   (events/start-run db :watch {:kind :watch :players [leo maya] :seed 1})))

(deftest a-showdown-from-start-to-end
  (dispatch ::events/set-games 25)
  (let [{:keys [job run-id]} (asked-for :run/start (dispatch ::events/start-showdown))]
    (is (= {:kind :games :players [leo maya nina]} (dissoc job :seeds)))
    (is (= 25 (count (:seeds job)) (count (distinct (:seeds job)))))
    (is (every? int? (:seeds job)))
    (is (= {:status :running :players [leo maya nina] :results [] :total 25}
           (select-keys (showdown) [:status :players :results :total])))
    (dispatch ::events/run-results run-id (wins "a" "b"))
    (dispatch ::events/run-results run-id (wins "a"))
    (is (= (wins "a" "b" "a") (:results (showdown))))
    (is (= {:total-games 3 :games-with-winner 3} (select-keys (:stats (showdown)) [:total-games :games-with-winner])))
    (is (= 120 (get-in (showdown) [:stats :turn-stats :median])))
    (dispatch ::events/run-ended run-id {:status :done})
    (is (= [:done nil nil] [(:status (showdown)) (:message (showdown)) (:run @app-db)]))
    (testing "and again, from nothing"
      (dispatch ::events/repeat-showdown)
      (is (= {:status :running :results [] :stats nil}
             (select-keys (showdown) [:status :results :stats]))))))

(deftest stale-results-are-ignored
  (dispatch ::events/start-showdown)
  (let [old (run-id)]
    (dispatch ::events/run-results old (wins "a"))
    (dispatch ::events/start-showdown)
    (let [before @app-db]
      (dispatch ::events/run-results old (wins "a" "b"))
      (dispatch ::events/run-ended old {:status :failed :message "Too late"})
      (is (= before @app-db)))
    (testing "also when nothing is running"
      (dispatch ::events/run-ended (run-id) {:status :done})
      (let [before @app-db]
        (dispatch ::events/run-results old (wins "a"))
        (dispatch ::events/run-results nil (wins "a"))
        (dispatch ::events/run-ended nil {:status :failed})
        (is (= before @app-db))))))

(deftest results-keep-their-own-players
  (dispatch ::events/start-showdown)
  (dispatch ::events/run-results (run-id) (wins "a"))
  (dispatch ::events/table-rename "a" "Zoe")
  (dispatch ::events/table-set-strategy "a" :impulsive)
  (dispatch ::events/table-remove-player "b")
  (dispatch ::events/run-results (run-id) (wins "a"))
  (is (= [leo maya nina] (:players (showdown))))
  (is (= ["Zoe" "Nina"] (names)))
  (dispatch ::events/run-ended (run-id) {:status :done})
  (is (= [leo maya nina] (:players (showdown))))
  (testing "and so does running it again"
    (is (= [leo maya nina]
           (get-in (asked-for :run/start (dispatch ::events/repeat-showdown)) [:job :players])
           (:players (showdown))))
    (is (= ["Zoe" "Nina"] (names)))))

(deftest starting-another-run-stops-the-first
  (dispatch ::events/start-showdown)
  (let [showdown-run (run-id)]
    (dispatch ::events/run-results showdown-run (wins "a" "b" "a" "a" "c"))
    (let [start (asked-for :run/start (dispatch ::watch))]
      (is (= {:kind :watch :players [leo maya] :seed 1} (:job start)))
      (is (= {:id (:run-id start) :owner :watch} (:run @app-db)))
      (is (not= showdown-run (:run-id start))))
    (is (= :stopped (:status (showdown))))
    (is (= 5 (count (:results (showdown)))))
    (is (= "Stopped after 5 games because another run started." (:message (showdown))))))

(deftest a-new-run-leaves-finished-ones-alone
  (dispatch ::events/start-showdown)
  (dispatch ::events/run-results (run-id) (wins "a"))
  (dispatch ::events/run-ended (run-id) {:status :done})
  (let [before (showdown)]
    (dispatch ::watch)
    (is (= before (showdown)))))

(deftest stopping-keeps-the-results
  (dispatch ::events/start-showdown)
  (dispatch ::events/run-results (run-id) (wins "a"))
  (is (contains? (into {} (dispatch ::events/stop-run)) :run/stop))
  (testing "including the last ones, which come after Stop is pressed"
    (dispatch ::events/run-results (run-id) (wins "b"))
    (dispatch ::events/run-ended (run-id) {:status :stopped})
    (is (= [:stopped "Stopped after 2 games."] [(:status (showdown)) (:message (showdown))]))
    (is (= 2 (count (:results (showdown)))))))

(deftest stopping-early
  (doseq [[results message] [[(wins) "Stopped before the first game finished."]
                             [(wins "a") "Stopped after 1 game."]]]
    (dispatch ::events/start-showdown)
    (dispatch ::events/run-results (run-id) results)
    (dispatch ::events/run-ended (run-id) {:status :stopped})
    (is (= message (:message (showdown))))))

(deftest failed-runs-say-why
  (doseq [[given shown] [["The run got stuck." "The run got stuck."]
                         ["" "The run stopped because of an error."]
                         [nil "The run stopped because of an error."]]]
    (dispatch ::events/start-showdown)
    (dispatch ::events/run-results (run-id) (wins "a"))
    (dispatch ::events/run-ended (run-id) {:status :failed :message given})
    (is (= [:failed shown 1] [(:status (showdown)) (:message (showdown)) (count (:results (showdown)))]))))

(deftest the-games-are-fetched-when-a-showdown-is-near
  (is (contains? (into {} (dispatch ::events/set-active-panel :showdown)) :run/prepare))
  (is (= [] (dispatch ::events/set-active-panel :home)))
  (is (= :home (:active-panel @app-db))))

(deftest a-screen-knows-its-stop-in-the-history
  (dispatch ::events/set-active-panel :home "first")
  (dispatch ::events/set-active-panel :home "second")
  (is (= [:home "second"] ((juxt :active-panel :stop) @app-db))))

(deftest leaving-the-screen-leaves-the-run-alone
  (dispatch ::events/set-active-panel :showdown)
  (dispatch ::events/start-showdown)
  (let [before (select-keys @app-db [:showdown :run])]
    (is (= [] (dispatch ::events/set-active-panel :home)))
    (dispatch ::events/set-active-panel :showdown)
    (is (= before (select-keys @app-db [:showdown :run])))))

(deftest after-a-showdown
  (dispatch ::events/start-showdown)
  (dispatch ::events/run-ended (run-id) {:status :done})
  (dispatch ::events/table-remove-player "a")
  (dispatch ::events/table-rename "b" "")
  (testing "watching goes with the players from the results"
    (let [effects (dispatch ::events/watch-showdown-players)]
      (is (= :watch (asked-for :navigate effects)))
      (is (= [leo maya nina] (:table @app-db) (second (asked-for :storage/write effects))))
      (is (can-run?))))
  (testing "changing players goes back to the cards"
    (dispatch ::events/change-players)
    (is (= :idle (:status (showdown))))))

;; ======= The table ===========================

(deftest table-survives-a-reload
  (dispatch ::events/table-move "c" -2)
  (dispatch ::events/table-set-strategy "b" :shark)
  (let [[key saved] (asked-for :storage/write (dispatch ::events/table-rename "a" "Zoe"))
        table       (:table @app-db)]
    (is (= events/table-key key))
    (is (= ["Nina" "Zoe" "Maya"] (names)))
    (dispatch ::events/initialize-db (edn/read-string (pr-str saved)))
    (is (= table (:table @app-db))))
  (testing "and a first visit or damaged data gives a table that works"
    (doseq [saved [nil "junk" [leo]]]
      (dispatch ::events/initialize-db saved)
      (is (= [:shark :steady :cautious :impulsive] (map :strategy (:table @app-db))))
      (is (can-run?)))))

(deftest every-change-saves-the-table
  (binding [strategies/*site-entries* [tunable]]
    (doseq [event [[::events/table-add-player]
                   [::events/table-remove-player "a"]
                   ;; Not one of the names that a new player can get
                   [::events/table-rename "b" "Zed"]
                   [::events/table-set-strategy "b" :tunable]
                   [::events/table-set-setting "b" :reserve 400]
                   [::events/table-move "c" -1]
                   [::events/table-shuffle-strategies]]
            :let [before  (:table @app-db)
                  effects (apply dispatch event)]]
      (when-not (= ::events/table-shuffle-strategies (first event))
        (is (not= before (:table @app-db)) event))
      (is (= [events/table-key (:table @app-db)] (asked-for :storage/write effects)) event))
    (is (= 3 (count (:table @app-db))))))

(deftest settings-are-kept-within-their-limits
  (binding [strategies/*site-entries* [tunable]]
    (dispatch ::events/table-set-strategy "a" :tunable)
    (dispatch ::events/table-set-setting "a" :reserve 5000)
    (is (= {:reserve 1000 :style :calm} (:settings (first (:table @app-db)))))))

;; ======= Names that can't be used yet ========

(deftest unusable-names-wait
  (doseq [[text message] [["" "Enter a name"]
                          ["maya " "That name is taken"]
                          ["Fifteen letters" "Use 14 characters or fewer"]]]
    (dispatch ::events/table-rename "a" text)
    (is (= {"a" text} (:name-drafts @app-db)))
    (is (= {"a" message} (subscribed ::subs/name-errors)))
    (is (= ["Leo" "Maya" "Nina"] (names)))
    (testing "and block the run"
      (is (not (can-run?)))
      (is (= [] (dispatch ::events/start-showdown)))
      (is (= :idle (:status (showdown))))))
  (testing "until there's one that can be used"
    (is (= "Zoe" (:name (first (second (asked-for :storage/write (dispatch ::events/table-rename "a" "Zoe")))))))
    (is (= {} (:name-drafts @app-db)))
    (is (= ["Zoe" "Maya" "Nina"] (names)))
    (is (can-run?))))

(deftest removing-a-player-forgets-their-draft
  (dispatch ::events/table-rename "a" "")
  (dispatch ::events/table-remove-player "a")
  (is (= {} (:name-drafts @app-db)))
  (is (can-run?))
  (testing "but not if they had to stay"
    (dispatch ::events/table-rename "b" "")
    (dispatch ::events/table-remove-player "b")
    (is (= {"b" ""} (:name-drafts @app-db)))))

(deftest a-freed-name-goes-to-the-one-waiting-for-it
  (testing "when it's changed"
    (dispatch ::events/table-rename "a" "Maya")
    (dispatch ::events/table-rename "b" "Zoe")
    (is (= [["Maya" "Zoe" "Nina"] {}] [(names) (:name-drafts @app-db)])))
  (testing "when its owner leaves"
    (dispatch ::events/table-rename "a" "Nina")
    (is (= ["Nina" "Zoe"]
           (map :name (second (asked-for :storage/write (dispatch ::events/table-remove-player "c")))))))
  (testing "to only one of them"
    (dispatch ::events/initialize-db [leo maya nina])
    (dispatch ::events/table-rename "a" "Nina")
    (dispatch ::events/table-rename "b" "Nina")
    (dispatch ::events/table-rename "c" "Zoe")
    (is (= [["Nina" "Maya" "Zoe"] {"b" "Nina"}] [(names) (:name-drafts @app-db)]))
    (is (= {"b" "That name is taken"} (subscribed ::subs/name-errors)))))

(deftest players-can-swap-names
  (dispatch ::events/table-rename "a" "Maya")
  (dispatch ::events/table-rename "b" " Leo")
  (is (= [["Maya" "Leo" "Nina"] {}] [(names) (:name-drafts @app-db)]))
  (testing "but not into a name someone still has"
    (dispatch ::events/table-rename "a" "Leo")
    (dispatch ::events/table-rename "b" "")
    (is (= [["Maya" "Leo" "Nina"] {"a" "Leo" "b" ""}] [(names) (:name-drafts @app-db)]))))
