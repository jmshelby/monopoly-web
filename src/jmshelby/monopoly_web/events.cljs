(ns jmshelby.monopoly-web.events
  (:require
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly.util.time :as time]
   [jmshelby.monopoly-web.db :as db]
   [jmshelby.monopoly-web.device :as device]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [counted]]
   [jmshelby.monopoly-web.player-templates :as templates]
   [jmshelby.monopoly-web.table :as table]))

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
       (#{:showdown :watch :lab} route)     (assoc :run/prepare nil)))))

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

(def code-key
  "Where the browser keeps the Lab's code between visits."
  "lab-code")

(def you
  "The visitor's own player in the Lab."
  {:id "you" :name "You" :color :you :strategy :custom})

(defn- new-opponents []
  (subvec (nth (iterate table/add-player [you]) 3) 1))

(re-frame/reg-event-fx
 ::initialize-db
 (fn [_ [_ saved saved-code]]
   (let [table (table/restore saved)]
     (cond-> {:db (-> (assoc db/default-db :table table)
                      (update :lab assoc
                              :opponents (new-opponents)
                              :code      (if (string? saved-code)
                                           saved-code
                                           templates/steady-player-template)))}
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

(defn- lab-players [db]
  (into [you] (get-in db [:lab :opponents])))

(defn- change-opponents
  "players are the opponents after you, so that none of them can get your name."
  [db players]
  (update db :lab
          (fn [{:keys [name-drafts] :as lab}]
            (let [{:keys [table name-drafts]} (use-names {:table players :name-drafts name-drafts})]
              (assoc lab :opponents (subvec table 1) :name-drafts name-drafts)))))

(defn- opponent? [db id]
  (some #(= id (:id %)) (get-in db [:lab :opponents])))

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
(reg-table-event ::table-move table/move)
(reg-table-event ::table-shuffle-strategies table/shuffle-strategies)

(defn- reg-player-event
  "Like reg-table-event, for a player who can also be an opponent in the Lab."
  [id f]
  (re-frame/reg-event-fx
   id
   (fn [{:keys [db]} [_ player-id & args]]
     (if (opponent? db player-id)
       {:db (change-opponents db (apply f (lab-players db) player-id args))}
       (change-table db (apply f (:table db) player-id args))))))

(reg-player-event ::table-set-strategy table/set-strategy)
(reg-player-event ::table-set-setting table/set-setting)

;; Half a name isn't used yet: it could be someone else's
(re-frame/reg-event-db
 ::type-name
 (fn [db [_ id text]]
   (assoc-in db (if (opponent? db id) [:lab :name-drafts id] [:name-drafts id]) text)))

(re-frame/reg-event-fx
 ::use-names
 (fn [{:keys [db]} _]
   (change-table (change-opponents db (lab-players db)) (:table db))))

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

(defn- count-up [{:keys [results elapsed-ms] :as run}]
  (assoc run :stats (results/stats results elapsed-ms)))

(defn- add-results
  "The statistics go through every result again, which takes a while when there
  are thousands. So they wait until there are 5% more, or the run ends."
  [run more]
  (let [{:keys [results stats] :as run}
        (-> run
            (update :results into more)
            (assoc :elapsed-ms (time/elapsed-ms (:started-at run) (time/now))))]
    (cond-> run
      (<= (* 1.05 (:total-games stats 0)) (count results)) count-up)))

(defn- count-the-last
  "The statistics of all results, if some weren't counted yet."
  [{:keys [results stats] :as run}]
  (cond-> run
    (< (:total-games stats 0) (count results)) count-up))

(defn- end-run [db {:keys [status message line reload?]}]
  (-> (if (= :watch (get-in db [:run :owner]))
        (update db :watch end-loading status message reload?)
        (update db (get-in db [:run :owner])
                #(assoc (count-the-last %)
                        :status  status
                        :message message
                        :line    line
                        :reload? reload?)))
      (assoc :run nil)))

(defn start-run
  "Effects that start a job for a screen. The owner is the key its state is
  under. Only one run exists at a time, so one in progress stops, and keeps
  its results."
  [db owner job]
  (let [run-id (str (random-uuid))]
    {:db        (assoc (cond-> db
                         (:run db) (end-run {:status  :stopped
                                             :message (stopped-message db " because another run started")
                                             :reload? false}))
                       :run {:id run-id :owner owner})
     :run/start {:run-id run-id :job job}}))

(defn- current-run?
  "False for a run that was replaced, which can still send something."
  [db run-id]
  (and (:run db) (= run-id (get-in db [:run :id]))))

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
 (fn [db [_ run-id {:keys [status message] :as end}]]
   (if (current-run? db run-id)
     (end-run db (assoc end :message (case status
                                       :done    nil
                                       :stopped (stopped-message db "")
                                       :failed  (if (str/blank? message)
                                                  "The run stopped because of an error."
                                                  message))))
     db)))

;; Ends in ::run-ended, after the last results
(re-frame/reg-event-fx
 ::stop-run
 (fn [_ _]
   {:run/stop nil}))

(defn- start-games
  "Starts many games for a screen. code is what the visitor's own player goes
  by, if there is one."
  [db owner players games code]
  (update-in (start-run db owner (cond-> {:kind    :games
                                          :players players
                                          :seeds   (vec (repeatedly games rng/new-seed))}
                                   code (assoc :code code)))
             [:db owner] assoc
             :status     :running
             :players    players
             :results    []
             :stats      nil
             :total      games
             :message    nil
             :line       nil
             :reload?    false
             :started-at (time/now)
             :elapsed-ms 0))

;; ======= Showdown ============================

(re-frame/reg-event-db
 ::set-games
 (fn [db [_ games]]
   (assoc-in db [:showdown :games] games)))

(defn- start-showdown [db players games]
  (assoc-in (start-games db :showdown players games nil)
            [:db :showdown :setting-up?] false))

(re-frame/reg-event-fx
 ::start-showdown
 (fn [{:keys [db]} _]
   ;; The box of the last name may not have been left
   (let [{:keys [db] :as effects} (change-table db (:table db))]
     (if (empty? (:name-drafts db))
       (merge effects (start-showdown db (:table db) (get-in db [:showdown :games])))
       effects))))

(re-frame/reg-event-fx
 ::repeat-showdown
 (fn [{:keys [db]} _]
   (let [{:keys [players total]} (:showdown db)]
     (start-showdown db players total))))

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

;; ======= Lab =================================

(re-frame/reg-event-fx
 ::set-code
 (fn [{:keys [db]} [_ code]]
   {:db            (assoc-in db [:lab :code] code)
    :storage/write [code-key code]}))

(re-frame/reg-event-db
 ::code-changed-elsewhere
 (fn [db [_ code]]
   (cond-> db (string? code) (assoc-in [:lab :code] code))))

(re-frame/reg-event-db
 ::set-lab-games
 (fn [db [_ text]]
   (assoc-in db [:lab :games] text)))

(re-frame/reg-event-db
 ::set-lab-tab
 (fn [db [_ tab]]
   (assoc-in db [:lab :tab] tab)))

(defn parse-games
  "The number of games that was typed for the Lab, or nil if it can't be used."
  [text]
  (when-let [digits (re-matches #"\d+" (str/trim text))]
    (let [games (js/parseInt digits)]
      (when (<= 1 games (device/max-games))
        games))))

(re-frame/reg-event-fx
 ::run-lab
 (fn [{:keys [db]} _]
   ;; The box of the last name may not have been left
   (let [db (change-opponents db (lab-players db))
         {:keys [code games name-drafts]} (:lab db)
         games (parse-games games)]
     (if (and games (empty? name-drafts))
       (assoc-in (start-games db :lab (lab-players db) games code)
                 [:db :lab :tab] :results)
       {:db db}))))
