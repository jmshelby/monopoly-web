(ns jmshelby.monopoly-web.events
  (:require
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly.core :as monopoly-core]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly.simulation :as core-sim]
   [jmshelby.monopoly.util.time :as time]
   [jmshelby.monopoly-web.db :as db]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [counted]]
   [jmshelby.monopoly-web.table :as table]))

(re-frame/reg-event-db
 ::initialize-db
 (fn [_ [_ saved-table]]
   (assoc db/default-db :table (table/restore saved-table))))

(re-frame/reg-event-fx
 ::navigate
 (fn [_ [_ route]]
   {:navigate route}))

(re-frame/reg-event-fx
 ::set-active-panel
 (fn [{:keys [db]} [_ route stop]]
   (cond-> {:db (assoc db :active-panel route :stop stop)}
     (= :showdown route) (assoc :run/prepare nil))))

(re-frame/reg-event-fx
 ::focus
 (fn [_ [_ & element-ids]]
   {:focus element-ids}))

;; ======= The table ===========================

(def table-key
  "Where the browser keeps the table between visits."
  "table")

(defn- use-names
  "Gives players the names they're waiting for, as soon as that's possible.
  Two players who want each other's names swap them."
  [{:keys [table name-drafts] :as db}]
  (let [usable? (fn [table [id text]] (nil? (table/name-error table id text)))
        rename  (fn [table [id text]] (table/rename table id text))]
    (if-let [draft (first (filter #(usable? table %) name-drafts))]
      (recur (assoc db
                    :table       (rename table draft)
                    :name-drafts (dissoc name-drafts (key draft))))
      (let [as-typed (mapv #(assoc % :name (get name-drafts (:id %) (:name %))) table)]
        (if (every? #(usable? as-typed %) name-drafts)
          (assoc db :table (reduce rename as-typed name-drafts) :name-drafts {})
          db)))))

(defn- change-table [{:keys [name-drafts] :as db} table]
  (let [db (use-names (assoc db
                             :table       table
                             :name-drafts (select-keys name-drafts (map :id table))))]
    {:db            db
     :storage/write [table-key (:table db)]}))

(defn- reg-table-event
  "An event that changes the table with f, which gets the table and then
  whatever comes with the event."
  [id f]
  (re-frame/reg-event-fx
   id
   (fn [{:keys [db]} [_ & args]]
     (change-table db (apply f (:table db) args)))))

(reg-table-event ::table-add-player table/add-player)
(reg-table-event ::table-remove-player table/remove-player)
(reg-table-event ::table-set-strategy table/set-strategy)
(reg-table-event ::table-set-setting table/set-setting)
(reg-table-event ::table-move table/move)
(reg-table-event ::table-shuffle-strategies table/shuffle-strategies)

(re-frame/reg-event-fx
 ::table-rename
 (fn [{:keys [db]} [_ id text]]
   (change-table (assoc-in db [:name-drafts id] text) (:table db))))

;; ======= Runs ================================

(defn- stopped-message [db reason]
  (let [games (count (get-in db [(get-in db [:run :owner]) :results]))]
    (if (zero? games)
      (str "Stopped before the first game finished" reason ".")
      (str "Stopped after " (counted games "game") reason "."))))

(defn- end-run [db status message]
  (-> db
      (update (get-in db [:run :owner]) assoc :status status :message message)
      (assoc :run nil)))

(defn start-run
  "Effects that start a job for a screen. The owner is the key its state is
  under. Only one run exists at a time, so one in progress stops, and keeps
  its results."
  [db owner job]
  (let [run-id (str (random-uuid))]
    {:db        (assoc (cond-> db
                         (:run db) (end-run :stopped (stopped-message db " because another run started")))
                       :run {:id run-id :owner owner})
     :run/start {:run-id run-id :job job}}))

(defn- current-run?
  "False for a run that was replaced, which can still send something."
  [db run-id]
  (and (:run db) (= run-id (get-in db [:run :id]))))

(defn- add-results [{:keys [results started-at] :as run} more]
  (let [results (into results more)]
    (assoc run
           :results results
           :stats   (results/stats results (time/elapsed-ms started-at (time/now))))))

(re-frame/reg-event-db
 ::run-results
 (fn [db [_ run-id results]]
   (if (current-run? db run-id)
     (update db (get-in db [:run :owner]) add-results results)
     db)))

(re-frame/reg-event-db
 ::run-ended
 (fn [db [_ run-id {:keys [status message]}]]
   (if (current-run? db run-id)
     (end-run db status (case status
                          :done    nil
                          :stopped (stopped-message db "")
                          :failed  (if (str/blank? message)
                                     "The run stopped because of an error."
                                     message)))
     db)))

;; Ends in ::run-ended, after the last results
(re-frame/reg-event-fx
 ::stop-run
 (fn [_ _]
   {:run/stop nil}))

;; ======= Showdown ============================

(re-frame/reg-event-db
 ::set-games
 (fn [db [_ games]]
   (assoc-in db [:showdown :games] games)))

(defn- start-showdown [db players]
  (let [games (get-in db [:showdown :games])]
    (update-in (start-run db :showdown {:kind    :games
                                        :players players
                                        :seeds   (vec (repeatedly games rng/new-seed))})
               [:db :showdown] assoc
               :status     :running
               :players    players
               :results    []
               :stats      nil
               :total      games
               :message    nil
               :started-at (time/now))))

(re-frame/reg-event-fx
 ::start-showdown
 (fn [{:keys [db]} _]
   (when (empty? (:name-drafts db))
     (start-showdown db (:table db)))))

(re-frame/reg-event-fx
 ::repeat-showdown
 (fn [{:keys [db]} _]
   (start-showdown db (get-in db [:showdown :players]))))

(re-frame/reg-event-db
 ::change-players
 (fn [db _]
   (assoc-in db [:showdown :status] :idle)))

(re-frame/reg-event-fx
 ::watch-showdown-players
 (fn [{:keys [db]} _]
   (assoc (change-table (assoc db :name-drafts {}) (get-in db [:showdown :players]))
          :navigate :watch)))

;; ======= For the old screens =================

(re-frame/reg-event-db
 ::update-players
 (fn [db [_ players]]
   (assoc-in db [:game-setup :players] players)))

(def min-players 2)
(def max-players 6)

(re-frame/reg-event-db
 ::set-player-profile
 (fn [db [_ idx profile]]
   (assoc-in db [:game-setup :players idx :profile] profile)))

(re-frame/reg-event-db
 ::add-player
 (fn [db _]
   (update-in db [:game-setup :players]
              #(if (< (count %) max-players)
                 (conj (vec %) {:profile :steady})
                 %))))

(re-frame/reg-event-db
 ::remove-player
 (fn [db [_ idx]]
   (update-in db [:game-setup :players]
              #(if (> (count %) min-players)
                 (vec (concat (subvec (vec %) 0 idx) (subvec (vec %) (inc idx))))
                 %))))

(defn- setup-profiles
  "Profile id per seat from the setup screen (4 steady players if unset)"
  [db]
  (let [players (get-in db [:game-setup :players])]
    (if (seq players)
      (mapv :profile players)
      [:steady :steady :steady :steady])))

;; Single game events 
(re-frame/reg-event-db
 ::set-single-game-state
 (fn [db [_ game-state]]
   (assoc-in db [:single-game :state] game-state)))

(re-frame/reg-event-db
 ::start-single-game
 (fn [db _]
   (let [profiles (setup-profiles db)
         player-count (count profiles)
         initial-log [(str "Starting complete monopoly game with " player-count " players...")
                      "Running game simulation..."]]
     (-> db
         (assoc-in [:single-game :running?] true)
         (assoc-in [:single-game :log] initial-log)
         (assoc-in [:single-game :state] nil))

     ;; Run the actual monopoly game in a setTimeout to avoid blocking UI
     (js/setTimeout
       (fn []
         (try
           (let [final-game-state (monopoly-core/rand-game-end-state profiles)
                 winner-id (when (= 1 (->> (:players final-game-state)
                                           (filter #(= :playing (:status %)))
                                           count))
                             (->> (:players final-game-state)
                                  (filter #(= :playing (:status %)))
                                  first
                                  :id))
                 transaction-count (count (:transactions final-game-state))
                 completion-log [(str "Game completed! Total transactions: " transaction-count)
                                (if winner-id
                                  (str "Winner: " winner-id)
                                  "Game ended without a clear winner")
                                (if (:exception final-game-state)
                                  (str "Game ended with exception: " (get-in final-game-state [:exception :message]))
                                  "")
                                (if (:failsafe-stop final-game-state)
                                  "Game ended due to failsafe limit"
                                  "")]]
             (re-frame/dispatch [::set-single-game-state final-game-state])
             (re-frame/dispatch [::add-game-log-entries completion-log])
             (re-frame/dispatch [::set-single-game-running false]))
           (catch js/Error e
             (re-frame/dispatch [::add-game-log-entry (str "Error running game: " (.-message e))])
             (re-frame/dispatch [::set-single-game-running false]))))
       100)

     db)))

(re-frame/reg-event-db
 ::stop-single-game
 (fn [db _]
   (-> db
       (assoc-in [:single-game :running?] false)
       (update-in [:single-game :log] conj "Game stopped by user"))))

(re-frame/reg-event-db
 ::add-game-log-entry
 (fn [db [_ entry]]
   (update-in db [:single-game :log] conj entry)))

(re-frame/reg-event-db
 ::add-game-log-entries
 (fn [db [_ entries]]
   (update-in db [:single-game :log] #(apply conj % entries))))

(re-frame/reg-event-db
 ::set-single-game-running
 (fn [db [_ running?]]
   (assoc-in db [:single-game :running?] running?)))

(re-frame/reg-event-db
 ::simulate-dice-roll
 (fn [db _]
   (let [running? (get-in db [:single-game :running?])
         game-state (get-in db [:single-game :state])]
     (if (and running? game-state (= :playing (:status game-state)))
       (let [current-player (get-in game-state [:current-turn :player])
             dice-roll [(+ 1 (rand-int 6)) (+ 1 (rand-int 6))]
             roll-total (apply + dice-roll)
             new-transactions (conj (:transactions game-state)
                                   {:type :roll
                                    :player current-player
                                    :roll dice-roll
                                    :total roll-total})
             updated-state (assoc game-state :transactions new-transactions)
             new-log-entries [(str current-player " rolled " dice-roll " (total: " roll-total ")")
                              (str current-player " moved " roll-total " spaces")]]
         (-> db
             (assoc-in [:single-game :state] updated-state)
             (update-in [:single-game :log] #(apply conj % new-log-entries))))
       db))))

;; UI state events
(re-frame/reg-event-db
 ::set-loading
 (fn [db [_ loading?]]
   (assoc db :loading? loading?)))

(re-frame/reg-event-db
 ::set-error
 (fn [db [_ error-message]]
   (assoc db :error-message error-message)))

;; Player Lab events
(re-frame/reg-event-db
 ::set-player-lab-code
 (fn [db [_ code]]
   (assoc-in db [:player-lab :code] code)))

(re-frame/reg-event-db
 ::set-player-lab-num-games
 (fn [db [_ num-games]]
   (assoc-in db [:player-lab :num-games] num-games)))

(re-frame/reg-event-db
 ::set-lab-opponent
 (fn [db [_ idx profile]]
   (assoc-in db [:player-lab :opponents idx] profile)))

(re-frame/reg-event-fx
 ::run-player-lab-simulation
 (fn [{:keys [db]} [_ code]]
   (let [num-games (get-in db [:player-lab :num-games] 300)  ;; Get from db, default to 300
         opponents (get-in db [:player-lab :opponents] [:steady :steady :steady])]

     ;; Store the code and start simulation with custom player code
     {;; Reset the various status attributes
      :db (-> db
              (assoc-in [:player-lab :code] code)
              (assoc-in [:player-lab :start-time] (time/now))
              (assoc-in [:player-lab :running?] true)
              (assoc-in [:player-lab :progress] 0)
              (assoc-in [:player-lab :total-games] num-games)
              (assoc-in [:player-lab :results] []))
      ;; Use custom player simulation with evaluated code
      :monopoly/custom-player-simulation {:num-games num-games
                                          :opponents opponents
                                          :player-code code
                                          :started-event ::player-lab-started
                                          :completion-event ::player-lab-game-finished}})))

(re-frame/reg-event-db
 ::set-player-lab-running
 (fn [db [_ running?]]
   (assoc-in db [:player-lab :running?] running?)))

(re-frame/reg-event-db
 ::player-lab-started
 (fn [db [_]]
   ;; Just return db - we don't need the output channel anymore
   db))

(defn calculate-custom-player-stats
  "Calculate statistics specific to custom player performance"
  [results]
  (let [player-count (or (some-> results first :seat-profiles count) 4)
        expected (/ 100.0 player-count)
        games-with-custom-player (->> results (filter :custom-player-id))
        custom-player-wins (->> games-with-custom-player (filter :custom-player-won))
        total-custom-games (count games-with-custom-player)
        custom-win-count (count custom-player-wins)
        custom-win-percentage (if (> total-custom-games 0)
                                (* 100.0 (/ custom-win-count total-custom-games))
                                0.0)]
    {:custom-player-games total-custom-games
     :custom-player-wins custom-win-count
     :custom-player-win-percentage custom-win-percentage
     :custom-player-player-count player-count
     :custom-player-expected-percentage expected
     :custom-player-performance-ratio (/ custom-win-percentage expected)}))

(re-frame/reg-event-fx
 ::player-lab-game-finished
 (fn [{:keys [db]} [_ game]]
   (let [start-time (get-in db [:player-lab :start-time])
         duration-ms (time/elapsed-ms start-time
                                      (time/now))
         total-games (get-in db [:player-lab :total-games])
         prev-results (get-in db [:player-lab :results])
         new-results (conj prev-results game)
         general-stats (core-sim/calculate-statistics new-results
                                                      (count new-results)
                                                      duration-ms)
         custom-stats (calculate-custom-player-stats new-results)
         new-stats (merge general-stats custom-stats)
         more-games? (not= total-games (count new-results))]

     ;; Update db with new results
     ;; Note: Custom player simulation handles its own game continuation
     {:db (-> db
             ;; Recalc new stats with this additional game
              (assoc-in [:player-lab :stats] new-stats)
             ;; Keep that game's results
              (assoc-in [:player-lab :results] new-results)
             ;; Update progress counter
              (assoc-in [:player-lab :progress] (count new-results))
              (assoc-in [:player-lab :running?] more-games?))})))
