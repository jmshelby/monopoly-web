(ns jmshelby.monopoly-web.events
  (:require
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly.simulation :as core-sim]
   [jmshelby.monopoly.util.time :as time]
   [jmshelby.monopoly-web.db :as db]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [counted]]
   [jmshelby.monopoly-web.table :as table]))

(re-frame/reg-event-fx
 ::navigate
 (fn [_ [_ route]]
   {:navigate route}))

;; ======= Playing a watched game ==============

(defn- last-frame [db]
  (dec (count (get-in db [:watch :data :frames]))))

(defn- pause [db]
  {:db            (assoc-in db [:watch :playing?] false)
   :playback/stop nil})

(defn- play
  "Goes on from the frame that's showing, unless that's the last one."
  [{{:keys [frame fast?]} :watch :as db}]
  (if (< frame (last-frame db))
    {:db             (assoc-in db [:watch :playing?] true)
     :playback/start (if fast? 12 3)} ; turns per second
    (pause db)))

;; ======= Moving between screens ==============

(re-frame/reg-event-fx
 ::set-active-panel
 (fn [{:keys [db]} [_ route stop]]
   (let [db (-> (assoc db :active-panel route :stop stop)
                ;; The log is at its top when Watch opens again
                (assoc-in [:watch :log-frame] nil))]
     (cond-> {:db db}
       (and (not= :watch route)
            (get-in db [:watch :playing?])) (merge (pause db))
       (#{:showdown :watch} route)          (assoc :run/prepare nil)))))

(re-frame/reg-event-fx
 ::page-hidden
 (fn [{:keys [db]} _]
   (when (get-in db [:watch :playing?])
     (pause db))))

(re-frame/reg-event-fx
 ::reload-page
 (fn [_ _]
   {:page/reload nil}))

(re-frame/reg-event-fx
 ::focus
 (fn [_ [_ & element-ids]]
   {:focus element-ids}))

;; ======= The table ===========================

(def table-key
  "Where the browser keeps the table between visits."
  "table")

(re-frame/reg-event-fx
 ::initialize-db
 (fn [_ [_ saved]]
   (let [table (table/restore saved)]
     (cond-> {:db (assoc db/default-db :table table)}
       ;; Even if the visitor never changes it, they get the same players next time
       (not= table saved) (assoc :storage/write [table-key table])))))

(defn- use-names
  "Gives players the names that were typed for them, if they can be used. The
  others wait until they can. Two players who want each other's names swap them."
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

;; Half a name isn't used yet: it could be someone else's
(re-frame/reg-event-db
 ::type-name
 (fn [db [_ id text]]
   (assoc-in db [:name-drafts id] text)))

(reg-table-event ::use-names identity)

;; ======= Runs ================================

(defn- stopped-message [db reason]
  (let [games (count (get-in db [(get-in db [:run :owner]) :results]))]
    (if (zero? games)
      (str "Stopped before the first game finished" reason ".")
      (str "Stopped after " (counted games "game") reason "."))))

(defn- end-loading
  "What Watch does when its run ends. Usually nothing, because by then it has
  the game. Its own Stop button doesn't end up here."
  [{:keys [status] :as watch} ended message reload?]
  (if (= :loading status)
    (assoc watch
           :status  :failed
           :reload? reload?
           :message (if (= :stopped ended)
                      "Stopped because another run started."
                      (or message "The run stopped because of an error.")))
    watch))

(defn- end-run [db status message reload?]
  (-> (if (= :watch (get-in db [:run :owner]))
        (update db :watch end-loading status message reload?)
        (update db (get-in db [:run :owner]) assoc :status status :message message))
      (assoc :run nil)))

(defn start-run
  "Effects that start a job for a screen. The owner is the key its state is
  under. Only one run exists at a time, so one in progress stops, and keeps
  its results."
  [db owner job]
  (let [run-id (str (random-uuid))]
    {:db        (assoc (cond-> db
                         (:run db) (end-run :stopped (stopped-message db " because another run started") false))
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

(defn- show-game
  "Puts a recording up for watching, and plays it if play? is true."
  [db recording play?]
  (let [db (update db :watch assoc :status :ready :data recording)]
    (if play? (play db) {:db db})))

(re-frame/reg-event-fx
 ::run-results
 [(re-frame/inject-cofx :autoplay?)]
 (fn [{:keys [db autoplay?]} [_ run-id results]]
   (when (current-run? db run-id)
     (if (= :watch (get-in db [:run :owner]))
       (show-game db (first results) (and autoplay? (= :watch (:active-panel db))))
       {:db (update db (get-in db [:run :owner]) add-results results)}))))

(re-frame/reg-event-db
 ::run-ended
 (fn [db [_ run-id {:keys [status message reload?]}]]
   (if (current-run? db run-id)
     (end-run db status (case status
                          :done    nil
                          :stopped (stopped-message db "")
                          :failed  (if (str/blank? message)
                                     "The run stopped because of an error."
                                     message))
              reload?)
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
               :setting-up? false
               :status      :running
               :players     players
               :results     []
               :stats       nil
               :total       games
               :message     nil
               :started-at  (time/now))))

(re-frame/reg-event-fx
 ::start-showdown
 (fn [{:keys [db]} _]
   ;; The box of the last name may not have been left
   (let [{:keys [db] :as effects} (change-table db (:table db))]
     (if (empty? (:name-drafts db))
       (merge effects (start-showdown db (:table db)))
       effects))))

(re-frame/reg-event-fx
 ::repeat-showdown
 (fn [{:keys [db]} _]
   (start-showdown db (get-in db [:showdown :players]))))

(re-frame/reg-event-db
 ::change-players
 (fn [db _]
   (assoc-in db [:showdown :setting-up?] true)))

(re-frame/reg-event-db
 ::back-to-results
 (fn [db _]
   (assoc-in db [:showdown :setting-up?] false)))

;; ======= Watch ===============================

(defn- start-watching [db players]
  (-> (start-run db :watch {:kind :watch :players players :seed (rng/new-seed)})
      (update-in [:db :watch] assoc
                 :status    :loading
                 :players   players
                 :message   nil
                 :data      nil
                 :frame     0
                 :playing?  false
                 :log-frame nil)
      (assoc :playback/stop nil)))

(re-frame/reg-event-fx
 ::watch-game
 (fn [{:keys [db]} _]
   ;; The box of the last name may not have been left
   (let [{:keys [db] :as effects} (change-table db (:table db))]
     (merge effects (start-watching db (:table db))))))

(re-frame/reg-event-fx
 ::watch-another-game
 (fn [{:keys [db]} _]
   (start-watching db (get-in db [:watch :players]))))

(re-frame/reg-event-fx
 ::watch-showdown-players
 (fn [{:keys [db]} _]
   (let [players (get-in db [:showdown :players])
         changed (change-table (assoc db :name-drafts {}) players)]
     (merge changed
            (start-watching (:db changed) players)
            {:navigate :watch}))))

(re-frame/reg-event-fx
 ::change-watched-players
 (fn [{:keys [db]} _]
   (cond-> (pause (update db :watch assoc :status :idle :data nil))
     ;; The game isn't ready yet, and nothing that still comes of it matters
     (= :watch (get-in db [:run :owner])) (-> (assoc-in [:db :run] nil)
                                              (assoc :run/stop nil)))))

(re-frame/reg-event-fx
 ::tick
 (fn [{:keys [db]} _]
   ;; One can still be on its way after a pause
   (when (get-in db [:watch :playing?])
     (let [db (update-in db [:watch :frame] inc)]
       (if (< (get-in db [:watch :frame]) (last-frame db))
         {:db db}
         (pause db))))))

(re-frame/reg-event-fx
 ::toggle-play
 (fn [{:keys [db]} _]
   (if (get-in db [:watch :playing?])
     (pause db)
     (play db))))

(re-frame/reg-event-fx
 ::seek
 (fn [{:keys [db]} [_ frame]]
   (pause (update db :watch assoc
                  :frame     (-> frame (min (last-frame db)) (max 0))
                  :log-frame nil))))

(re-frame/reg-event-fx
 ::replay
 (fn [{:keys [db]} _]
   (play (update db :watch assoc :frame 0 :log-frame nil))))

(re-frame/reg-event-fx
 ::toggle-speed
 (fn [{:keys [db]} _]
   (let [db (update-in db [:watch :fast?] not)]
     (if (get-in db [:watch :playing?])
       (play db)
       {:db db}))))

(re-frame/reg-event-db
 ::toggle-heat-map
 (fn [db _]
   (update-in db [:watch :heat?] not)))

(re-frame/reg-event-db
 ::set-watch-tab
 (fn [db [_ tab]]
   (update db :watch assoc :tab tab :log-frame nil)))

(re-frame/reg-event-db
 ::read-log
 (fn [db [_ reading?]]
   (update db :watch (fn [{:keys [frame log-frame] :as watch}]
                       (assoc watch :log-frame (when reading? (or log-frame frame)))))))

;; ======= For the old screens =================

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
