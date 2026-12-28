(ns jmshelby.monopoly-web.subs
  (:require
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.table :as table]))

(re-frame/reg-sub
 ::active-panel
 (fn [db _]
   (:active-panel db)))

(re-frame/reg-sub
 ::stop
 (fn [db _]
   (:stop db)))

;; ======= The table ===========================

(re-frame/reg-sub
 ::table
 (fn [db _]
   (:table db)))

(re-frame/reg-sub
 ::name-drafts
 (fn [db _]
   (:name-drafts db)))

(re-frame/reg-sub
 ::name-errors
 :<- [::table]
 :<- [::name-drafts]
 (fn [[table drafts] _]
   (into {} (for [[id text] drafts
                  :let [error (table/name-error table id text)]
                  :when error]
              [id error]))))

(re-frame/reg-sub
 ::can-run?
 :<- [::name-errors]
 (fn [errors _]
   (empty? errors)))

;; ======= Runs ================================

;; The route of the screen that has a run going, or nil
(re-frame/reg-sub
 ::running
 (fn [db _]
   (get-in db [:run :owner])))

;; ======= Showdown ============================

(re-frame/reg-sub
 ::showdown
 (fn [db _]
   (:showdown db)))

(re-frame/reg-sub
 ::showdown-report
 :<- [::showdown]
 (fn [{:keys [status stats results players]} _]
   (results/report stats results players {:running? (= :running status)})))

;; ======= Watch ===============================

(re-frame/reg-sub
 ::watch
 (fn [db _]
   (:watch db)))

(re-frame/reg-sub
 ::recording
 :<- [::watch]
 (fn [watch _]
   (:data watch)))

(re-frame/reg-sub
 ::big-moments
 :<- [::recording]
 (fn [recording _]
   (filterv :moment (:log recording))))

;; ======= For the old screens =================

;; UI state subscriptions
(re-frame/reg-sub
 ::loading?
 (fn [db _]
   (:loading? db)))

(re-frame/reg-sub
 ::error-message
 (fn [db _]
   (:error-message db)))

;; Player Lab subscriptions
(re-frame/reg-sub
 ::player-lab-code
 (fn [db _]
   (get-in db [:player-lab :code])))

(re-frame/reg-sub
 ::player-lab-running?
 (fn [db _]
   (get-in db [:player-lab :running?])))

(re-frame/reg-sub
 ::player-lab-progress
 (fn [db _]
   (get-in db [:player-lab :progress])))

(re-frame/reg-sub
 ::player-lab-total
 (fn [db _]
   (get-in db [:player-lab :total-games])))

(re-frame/reg-sub
 ::player-lab-results
 (fn [db _]
   (get-in db [:player-lab :results])))

(re-frame/reg-sub
 ::player-lab-stats
 (fn [db _]
   (get-in db [:player-lab :stats])))

(re-frame/reg-sub
 ::player-lab-num-games
 (fn [db _]
   (get-in db [:player-lab :num-games])))

(re-frame/reg-sub
 ::lab-opponents
 (fn [db _]
   (get-in db [:player-lab :opponents])))
