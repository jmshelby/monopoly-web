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
   (into {} (for [[id text] drafts]
              [id (table/name-error table id text)]))))

(re-frame/reg-sub
 ::can-run?
 :<- [::name-drafts]
 (fn [drafts _]
   (empty? drafts)))

;; ======= Showdown ============================

(re-frame/reg-sub
 ::showdown
 (fn [db _]
   (:showdown db)))

(re-frame/reg-sub
 ::showdown-report
 :<- [::showdown]
 (fn [{:keys [stats results players]} _]
   (results/report stats results players)))

;; ======= For the old screens =================

(re-frame/reg-sub
 ::players
 (fn [db _]
   (get-in db [:game-setup :players])))

;; Single game subscriptions
(re-frame/reg-sub
 ::single-game-state
 (fn [db _]
   (get-in db [:single-game :state])))

(re-frame/reg-sub
 ::single-game-running?
 (fn [db _]
   (get-in db [:single-game :running?])))

(re-frame/reg-sub
 ::game-log
 (fn [db _]
   (get-in db [:single-game :log])))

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
