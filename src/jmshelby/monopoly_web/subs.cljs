(ns jmshelby.monopoly-web.subs
  (:require
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.events :as events]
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

(defn- name-errors [table drafts]
  (into {} (for [[id text] drafts
                 :let [error (table/name-error table id text)]
                 :when error]
             [id error])))

(re-frame/reg-sub
 ::name-errors
 :<- [::table]
 :<- [::name-drafts]
 (fn [[table drafts] _]
   (name-errors table drafts)))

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

(defn- report [{:keys [status stats results players]} _]
  (results/report stats results players {:running? (= :running status)}))

;; ======= Showdown ============================

(re-frame/reg-sub
 ::showdown
 (fn [db _]
   (:showdown db)))

(re-frame/reg-sub
 ::showdown-report
 :<- [::showdown]
 report)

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

;; ======= Lab =================================

(re-frame/reg-sub
 ::lab
 (fn [db _]
   (:lab db)))

(re-frame/reg-sub
 ::opponent-errors
 :<- [::lab]
 (fn [{:keys [opponents name-drafts]} _]
   (name-errors (into [events/you] opponents) name-drafts)))

(re-frame/reg-sub
 ::lab-report
 :<- [::lab]
 report)
