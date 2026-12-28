(ns jmshelby.monopoly-web.events-test
  (:require
   [cljs.test :refer [deftest is testing use-fixtures]]
   [clojure.edn :as edn]
   [re-frame.core :as re-frame]
   [re-frame.db :refer [app-db]]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.player-templates :as templates]
   [jmshelby.monopoly-web.strategies :as strategies]
   [jmshelby.monopoly-web.strategies-test :refer [tunable]]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.test-helpers
    :refer [effects recording autoplay? stubbed-effects subscribed wins]]))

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

(defn- rename
  "Types a name and leaves the box."
  [id text]
  (dispatch ::events/type-name id text)
  (dispatch ::events/use-names))

;; ======= Runs ================================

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
             (select-keys (showdown) [:status :results :stats]))))
    (testing "with as many games, whatever was chosen since"
      (dispatch ::events/set-games 10000)
      (is (= 25 (count (:seeds (:job (asked-for :run/start (dispatch ::events/repeat-showdown)))))))
      (is (= 25 (:total (showdown)))))))

(deftest statistics-wait-for-enough-new-results
  (dispatch ::events/start-showdown)
  (let [add!    (fn [n] (dispatch ::events/run-results (run-id) (apply wins (repeat n "a"))))
        counted (fn [] [(count (:results (showdown))) (:total-games (:stats (showdown)))])]
    (add! 1000)
    (is (= [1000 1000] (counted)))
    (add! 49)
    (is (= [1049 1000] (counted)))
    (add! 1)
    (is (= [1050 1050] (counted)))
    (add! 2)
    (is (= [1052 1050] (counted)))
    (testing "and never leave any out at the end"
      (dispatch ::events/run-ended (run-id) {:status :stopped})
      (is (= [1052 1052] (counted))))))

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
  (rename "a" "Zoe")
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
    (let [start (asked-for :run/start (dispatch ::events/watch-game))]
      (is (= :watch (get-in start [:job :kind])))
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
    (dispatch ::events/watch-game)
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

(deftest the-games-are-fetched-when-they-may-be-needed
  (doseq [route [:showdown :watch :lab]]
    (is (contains? (into {} (dispatch ::events/set-active-panel route)) :run/prepare)))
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
  (rename "b" "")
  (testing "watching goes with the players from the results"
    (let [effects (dispatch ::events/watch-showdown-players)]
      (is (= :watch (asked-for :navigate effects)))
      (is (= [leo maya nina] (:table @app-db) (second (asked-for :storage/write effects))))
      (is (= [leo maya nina] (get-in (asked-for :run/start effects) [:job :players])))
      (is (= :loading (get-in @app-db [:watch :status])))
      (is (can-run?))))
  (testing "the results are still there while the players change"
    (dispatch ::events/start-showdown)
    (dispatch ::events/run-results (run-id) (wins "a"))
    (dispatch ::events/run-ended (run-id) {:status :stopped})
    (let [results (showdown)]
      (is (not (:setting-up? results)))
      (dispatch ::events/change-players)
      (is (= (assoc results :setting-up? true) (showdown)))
      (dispatch ::events/back-to-results)
      (is (= results (showdown)))
      (testing "until the next run"
        (dispatch ::events/change-players)
        (dispatch ::events/start-showdown)
        (is (= [false :running []] ((juxt :setting-up? :status :results) (showdown))))))))

(deftest which-screen-has-a-run-going
  (is (nil? (subscribed ::subs/running)))
  (dispatch ::events/start-showdown)
  (is (= :showdown (subscribed ::subs/running)))
  (dispatch ::events/watch-game)
  (is (= :watch (subscribed ::subs/running)))
  (dispatch ::events/run-ended (run-id) {:status :done})
  (is (nil? (subscribed ::subs/running))))

;; ======= Watch ===============================

(defn- watch [] (:watch @app-db))
(defn- frame [] (:frame (watch)))

(defn- asked-for? [effect effects]
  (contains? (into {} effects) effect))

(defn- start-game
  "Opens Watch and starts a game that's ready at once. Returns the effects of
  its arrival."
  []
  (dispatch ::events/set-active-panel :watch)
  (dispatch ::events/watch-game)
  (let [id      (run-id)
        effects (dispatch ::events/run-results id [recording])]
    (dispatch ::events/run-ended id {:status :done})
    effects))

(deftest a-game-to-watch-is-played-first
  (let [{:keys [job]} (asked-for :run/start (dispatch ::events/watch-game))]
    (is (= {:kind :watch :players [leo maya nina]} (dissoc job :seed)))
    (is (int? (:seed job)))
    (is (= {:status :loading :players [leo maya nina] :data nil :playing? false}
           (select-keys (watch) [:status :players :data :playing?])))
    (testing "in the order at the table, and with a new seed each time"
      (dispatch ::events/table-move "c" -2)
      (let [again (:job (asked-for :run/start (dispatch ::events/watch-game)))]
        (is (= [nina leo maya] (:players again)))
        (is (not= (:seed job) (:seed again)))))
    (testing "with a name whose box wasn't left"
      (dispatch ::events/type-name "a" "Bo")
      (is (= ["Nina" "Bo" "Maya"]
             (map :name (get-in (asked-for :run/start (dispatch ::events/watch-game)) [:job :players])))))))

(deftest a-game-starts-playing-by-itself
  (let [effects (start-game)]
    (is (asked-for? :playback/start effects))
    (is (= {:status :ready :data recording :frame 0 :playing? true :message nil}
           (select-keys (watch) [:status :data :frame :playing? :message])))
    (is (nil? (:run @app-db))))
  (testing "unless the visitor prefers that nothing moves by itself"
    (reset! autoplay? false)
    (is (not (asked-for? :playback/start (start-game))))
    (is (= [:ready false] ((juxt :status :playing?) (watch))))
    (testing "but then it can still be played"
      (is (asked-for? :playback/start (dispatch ::events/toggle-play)))
      (is (:playing? (watch)))))
  (testing "or is on another screen"
    (reset! autoplay? true)
    (dispatch ::events/watch-game)
    (dispatch ::events/set-active-panel :home)
    (is (not (asked-for? :playback/start (dispatch ::events/run-results (run-id) [recording]))))
    (is (= [:ready false] ((juxt :status :playing?) (watch))))))

(deftest a-game-plays-to-its-last-turn
  (start-game)
  (is (= [] (dispatch ::events/tick)))
  (is (= [1 true] [(frame) (:playing? (watch))]))
  (dispatch ::events/tick)
  (let [effects (dispatch ::events/tick)]
    (is (asked-for? :playback/stop effects))
    (is (= [3 false] [(frame) (:playing? (watch))])))
  (testing "and a late tick changes nothing"
    (let [before (watch)]
      (dispatch ::events/tick)
      (is (= before (watch))))))

(deftest playing-and-pausing
  (start-game)
  (is (asked-for? :playback/stop (dispatch ::events/toggle-play)))
  (dispatch ::events/tick)
  (is (= [0 false] [(frame) (:playing? (watch))]))
  (is (asked-for? :playback/start (dispatch ::events/toggle-play)))
  (is (:playing? (watch))))

(deftest normal-and-fast
  (is (= 3 (asked-for :playback/start (start-game))))
  (is (= 12 (asked-for :playback/start (dispatch ::events/toggle-speed))))
  (is (= 3 (asked-for :playback/start (dispatch ::events/toggle-speed))))
  (testing "changing it doesn't start a paused game"
    (dispatch ::events/toggle-play)
    (is (= [] (dispatch ::events/toggle-speed)))
    (is (= 12 (asked-for :playback/start (dispatch ::events/toggle-play)))))
  (testing "and it stays for the next game"
    (is (= 12 (asked-for :playback/start (start-game))))))

(deftest jumping-to-a-turn
  (start-game)
  (doseq [[wanted shown] [[2 2] [99 3] [-1 0] [##Inf 3]]]
    (is (asked-for? :playback/stop (dispatch ::events/seek wanted)))
    (is (= [shown false] [(frame) (:playing? (watch))]) wanted)))

(deftest leaving-watch-pauses
  (start-game)
  (dispatch ::events/tick)
  (is (not (asked-for? :playback/stop (dispatch ::events/set-active-panel :watch))))
  (is (:playing? (watch)))
  (is (asked-for? :playback/stop (dispatch ::events/set-active-panel :lab)))
  (is (= [:ready 1 false] ((juxt :status :frame :playing?) (watch))))
  (testing "and coming back doesn't lose the place"
    (dispatch ::events/set-active-panel :watch)
    (is (= [:ready 1 false] ((juxt :status :frame :playing?) (watch))))))

(deftest hiding-the-page-pauses
  (start-game)
  (is (asked-for? :playback/stop (dispatch ::events/page-hidden)))
  (is (= [:ready false] ((juxt :status :playing?) (watch))))
  (is (= [] (dispatch ::events/page-hidden)) "nothing to do for a game that isn't playing"))

(deftest replaying
  (start-game)
  (dispatch ::events/seek 3)
  (let [data    (:data (watch))
        effects (dispatch ::events/replay)]
    (is (asked-for? :playback/start effects))
    (is (not (asked-for? :run/start effects)))
    (is (identical? data (:data (watch))))
    (is (= [0 true] [(frame) (:playing? (watch))]))))

(deftest another-game-with-the-same-players
  (let [seed (get-in (asked-for :run/start (dispatch ::events/watch-game)) [:job :seed])]
    (dispatch ::events/run-results (run-id) [recording])
    (dispatch ::events/seek 3)
    (testing "even if the table has changed since"
      (dispatch ::events/table-move "c" -2)
      (rename "a" "Zoe"))
    (let [effects       (dispatch ::events/watch-another-game)
          {:keys [job]} (asked-for :run/start effects)]
      (is (= [leo maya nina] (:players job)))
      (is (not= seed (:seed job)))
      (is (asked-for? :playback/stop effects))
      (is (= [:loading nil 0] ((juxt :status :data :frame) (watch)))))))

(deftest back-to-the-cards
  (testing "from a game"
    (start-game)
    (let [effects (dispatch ::events/change-watched-players)]
      (is (asked-for? :playback/stop effects))
      (is (not (asked-for? :run/stop effects)))
      (is (= [:idle false nil] ((juxt :status :playing? :data) (watch))))))
  (testing "from one that isn't ready, which can still arrive"
    (dispatch ::events/watch-game)
    (let [id (run-id)]
      (is (asked-for? :run/stop (dispatch ::events/change-watched-players)))
      (is (= [] (dispatch ::events/run-results id [recording])))
      (dispatch ::events/run-ended id {:status :stopped})
      (is (= [:idle false nil nil] ((juxt :status :playing? :data :message) (watch))))
      (is (nil? (:run @app-db))))))

(deftest a-running-showdown-goes-on-when-a-watched-game-is-put-away
  (start-game)
  (dispatch ::events/start-showdown)
  (is (not (asked-for? :run/stop (dispatch ::events/change-watched-players))))
  (is (= :running (:status (showdown)))))

(deftest a-game-that-cant-be-shown-says-why
  (doseq [[given shown] [["The run got stuck." "The run got stuck."]
                         ["" "The run stopped because of an error."]]]
    (dispatch ::events/watch-game)
    (dispatch ::events/run-ended (run-id) {:status :failed :message given})
    (is (= [:failed shown] ((juxt :status :message) (watch)))))
  (testing "also when its run is done and there still isn't a game"
    (dispatch ::events/watch-game)
    (dispatch ::events/run-ended (run-id) {:status :done})
    (is (= [:failed "The run stopped because of an error."] ((juxt :status :message) (watch)))))
  (testing "also when another run takes its place"
    (dispatch ::events/watch-game)
    (dispatch ::events/start-showdown)
    (is (= [:failed "Stopped because another run started."] ((juxt :status :message) (watch))))
    (is (= :running (:status (showdown)))))
  (testing "and whether only loading the page again helps"
    (dispatch ::events/watch-game)
    (dispatch ::events/run-ended (run-id) {:status :failed :message "Too old" :reload? true})
    (is (:reload? (watch)))
    (dispatch ::events/watch-game)
    (dispatch ::events/run-ended (run-id) {:status :failed :message "No connection" :reload? false})
    (is (not (:reload? (watch)))))
  (testing "but a game that's here stays, however its run ends"
    (doseq [end! [#(dispatch ::events/run-ended (run-id) {:status :done})
                  #(dispatch ::events/run-ended (run-id) {:status :stopped})
                  #(dispatch ::events/run-ended (run-id) {:status :failed :message "Too late"})
                  #(dispatch ::events/start-showdown)]]
      (dispatch ::events/set-active-panel :watch)
      (dispatch ::events/watch-game)
      (dispatch ::events/run-results (run-id) [recording])
      (let [before (watch)]
        (end!)
        (is (= :ready (:status before)))
        (is (= before (watch)))))))

(deftest reading-the-log
  (start-game)
  (dispatch ::events/tick)
  (dispatch ::events/read-log true)
  (dispatch ::events/tick)
  (testing "keeps it at the turn it was at"
    (is (= [2 1] [(frame) (:log-frame (watch))]))
    (dispatch ::events/read-log true)
    (is (= 1 (:log-frame (watch)))))
  (testing "until the reader is done, goes to another turn or leaves"
    (doseq [event [[::events/read-log false] [::events/seek 0] [::events/replay]
                   [::events/set-watch-tab :log] [::events/set-active-panel :lab]]]
      (dispatch ::events/read-log true)
      (is (some? (:log-frame (watch))))
      (apply dispatch event)
      (is (nil? (:log-frame (watch))) event))))

;; ======= The table ===========================

(deftest table-survives-a-reload
  (dispatch ::events/table-move "c" -2)
  (dispatch ::events/table-set-strategy "b" :shark)
  (let [[key saved] (asked-for :storage/write (rename "a" "Zoe"))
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

(deftest a-new-table-is-saved-right-away
  (doseq [saved [nil "junk" [leo (assoc maya :strategy :gone)]]]
    (let [effects (dispatch ::events/initialize-db saved)]
      (is (= [events/table-key (:table @app-db)] (asked-for :storage/write effects)))))
  (testing "but not one that was saved already"
    (is (= [] (dispatch ::events/initialize-db [leo maya nina])))))

(deftest every-change-saves-the-table
  ;; Not one of the names that a new player can get
  (dispatch ::events/type-name "b" "Zed")
  (binding [strategies/*site-entries* [tunable]]
    (doseq [event [[::events/use-names]
                   [::events/table-add-player]
                   [::events/table-remove-player "a"]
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

;; ======= Names ===============================

(deftest typing-a-name-changes-nothing-yet
  (doseq [text ["Le" "L" "" "Z" "Zo" "Zoe"]]
    (is (= [] (dispatch ::events/type-name "a" text)))
    (is (= {"a" text} (:name-drafts @app-db)))
    (is (= ["Leo" "Maya" "Nina"] (names))))
  (testing "until the box is left"
    (is (= "Zoe" (:name (first (second (asked-for :storage/write (dispatch ::events/use-names)))))))
    (is (= [["Zoe" "Maya" "Nina"] {}] [(names) (:name-drafts @app-db)])))
  (testing "or a showdown starts"
    (dispatch ::events/type-name "a" "Bo")
    (is (can-run?))
    (let [effects (dispatch ::events/start-showdown)]
      (is (= ["Bo" "Maya" "Nina"] (names)
             (map :name (second (asked-for :storage/write effects)))
             (map :name (get-in (asked-for :run/start effects) [:job :players])))))))

(deftest unusable-names-wait
  (doseq [[text message] [["" "Enter a name"]
                          ["maya " "That name is taken"]
                          ["Fifteen letters" "Use 14 characters or fewer"]]]
    (dispatch ::events/type-name "a" text)
    (testing "with a message right away"
      (is (= {"a" message} (subscribed ::subs/name-errors))))
    (dispatch ::events/use-names)
    (is (= {"a" text} (:name-drafts @app-db)))
    (is (= {"a" message} (subscribed ::subs/name-errors)))
    (is (= ["Leo" "Maya" "Nina"] (names)))
    (testing "and block the run"
      (is (not (can-run?)))
      (is (nil? (asked-for :run/start (dispatch ::events/start-showdown))))
      (is (= :idle (:status (showdown))))))
  (testing "until there's one that can be used"
    (dispatch ::events/type-name "a" "Zoe")
    (is (= {} (subscribed ::subs/name-errors)))
    (is (can-run?))
    (dispatch ::events/use-names)
    (is (= [["Zoe" "Maya" "Nina"] {}] [(names) (:name-drafts @app-db)]))))

(deftest removing-a-player-forgets-their-draft
  (rename "a" "")
  (dispatch ::events/table-remove-player "a")
  (is (= {} (:name-drafts @app-db)))
  (is (can-run?))
  (testing "but not if they had to stay"
    (rename "b" "")
    (dispatch ::events/table-remove-player "b")
    (is (= {"b" ""} (:name-drafts @app-db)))))

(deftest a-freed-name-goes-to-the-one-waiting-for-it
  (testing "when it's changed, but not while its owner is still typing"
    (rename "a" "Maya")
    (doseq [text ["May" "Maya"]]
      (dispatch ::events/type-name "b" text)
      (is (= ["Leo" "Maya" "Nina"] (names))))
    (dispatch ::events/use-names)
    (is (= ["Leo" "Maya" "Nina"] (names)))
    (rename "b" "Zoe")
    (is (= [["Maya" "Zoe" "Nina"] {}] [(names) (:name-drafts @app-db)])))
  (testing "when its owner leaves"
    (rename "a" "Nina")
    (is (= ["Nina" "Zoe"]
           (map :name (second (asked-for :storage/write (dispatch ::events/table-remove-player "c")))))))
  (testing "to only one of them"
    (dispatch ::events/initialize-db [leo maya nina])
    (rename "a" "Nina")
    (rename "b" "Nina")
    (rename "c" "Zoe")
    (is (= [["Nina" "Maya" "Zoe"] {"b" "Nina"}] [(names) (:name-drafts @app-db)]))
    (is (= {"b" "That name is taken"} (subscribed ::subs/name-errors)))))

(deftest players-can-swap-names
  (rename "a" "Maya")
  (rename "b" " Leo")
  (is (= [["Maya" "Leo" "Nina"] {}] [(names) (:name-drafts @app-db)]))
  (testing "but not into a name someone still has"
    (rename "a" "Leo")
    (rename "b" "")
    (is (= [["Maya" "Leo" "Nina"] {"a" "Leo" "b" ""}] [(names) (:name-drafts @app-db)]))))

;; ======= Lab =================================

(defn- lab [] (:lab @app-db))
(defn- opponents [] (:opponents (lab)))
(defn- lab-errors [] (vals (subscribed ::subs/opponent-errors)))

(deftest fewer-games-on-a-phone
  (set! js/globalThis.matchMedia (fn [_] #js {:matches true}))
  (try
    (is (= [2500 nil] (map events/parse-games ["2500" "2501"])))
    (finally (js-delete js/globalThis "matchMedia"))))

(deftest number-of-games-in-the-lab
  (is (= [1 10000 100] (map events/parse-games ["1" "10000" " 100 "])))
  (is (every? nil? (map events/parse-games ["" "0" "10001" "2.5" "abc" "-3"]))))

(deftest a-lab-run
  (dispatch ::events/set-lab-games " 5 ")
  (dispatch ::events/set-code "(def x 1)")
  (let [players               (into [events/you] (opponents))
        {:keys [job run-id]} (asked-for :run/start (dispatch ::events/run-lab))]
    (is (= {:kind :games :players players :code "(def x 1)"} (dissoc job :seeds)))
    (is (= 5 (count (distinct (:seeds job)))))
    (is (= {:status :running :players players :total 5 :tab :results}
           (select-keys (lab) [:status :players :total :tab])))
    (is (= :lab (subscribed ::subs/running)))
    (dispatch ::events/run-results run-id (wins "you" nil))
    (is (= 2 (count (:results (lab))) (:total-games (:stats (lab)))))
    (testing "that ends with an error says on which line, until the next one"
      (dispatch ::events/run-ended run-id {:status :failed :message "boom" :line 3})
      (is (= [:failed "boom" 3] ((juxt :status :message :line) (lab))))
      (dispatch ::events/run-lab)
      (is (= [:running nil nil []] ((juxt :status :message :line :results) (lab)))))))

(deftest a-lab-run-needs-a-number-and-names
  (let [id     (:id (first (opponents)))
        starts #(some? (asked-for :run/start (dispatch ::events/run-lab)))]
    (dispatch ::events/set-lab-games "0")
    (is (not (starts)))
    (dispatch ::events/set-lab-games "1")
    (rename id "you")
    (is (= ["That name is taken"] (lab-errors)))
    (is (not (starts)))
    (testing "which has nothing to do with the table"
      (is (can-run?))
      (is (= {} (subscribed ::subs/name-errors))))
    (testing "and a name that's still being typed counts"
      (dispatch ::events/type-name id "Zed")
      (is (starts))
      (is (= ["You" "Zed"] (map :name (take 2 (:players (lab)))))))))

(deftest opponents-can-change
  (is (= [:steady :steady :steady] (map :strategy (opponents))))
  (is (apply distinct? (map :color (cons events/you (opponents)))))
  (let [id     (:id (second (opponents)))
        before (:table @app-db)]
    (is (nil? (asked-for :storage/write (dispatch ::events/table-set-strategy id :shark))))
    (is (= [:steady :shark :steady] (map :strategy (opponents))))
    (is (= before (:table @app-db)))))

(deftest lab-code-is-kept
  (is (= templates/steady-player-template (:code (lab))))
  (let [[key saved] (asked-for :storage/write (dispatch ::events/set-code "(def x \"é\\n\")"))]
    (is (= events/code-key key))
    (dispatch ::events/initialize-db [leo maya nina] (edn/read-string (pr-str saved)))
    (is (= "(def x \"é\\n\")" (:code (lab)))))
  (testing "unless what's saved is damaged"
    (dispatch ::events/initialize-db [leo maya nina] {:a 1})
    (is (= templates/steady-player-template (:code (lab))))))
