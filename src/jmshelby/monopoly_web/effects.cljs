(ns jmshelby.monopoly-web.effects
  "The effects that events ask for. These are the ones that need a browser."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.runner :as runner]
   [jmshelby.monopoly-web.storage :as storage]))

;; Stops the latest run, or does nothing once that's over
(defonce ^:private stop-latest! (atom (constantly nil)))

(re-frame/reg-fx
 :run/prepare
 (fn [_]
   (runner/prepare!)))

(re-frame/reg-fx
 :run/start
 (fn [{:keys [run-id job]}]
   ;; The runner would let them run side by side
   (@stop-latest!)
   (reset! stop-latest!
           (runner/start! {:job        job
                           :on-results #(re-frame/dispatch [::events/run-results run-id %])
                           :on-end     #(re-frame/dispatch [::events/run-ended run-id %])}))))

(re-frame/reg-fx
 :run/stop
 (fn [_]
   (@stop-latest!)))

(re-frame/reg-fx
 :storage/write
 (fn [[key data]]
   (storage/write-edn! key data)))

(re-frame/reg-fx
 :navigate
 routes/go!)

;; Moves the keyboard to the first of these elements that's there and can be
;; used, once the page shows what has changed. For when a button goes away
;; because it was pressed.
(re-frame/reg-fx
 :focus
 (fn [element-ids]
   (r/after-render
    #(some-> (some (fn [id]
                     (let [element (js/document.getElementById id)]
                       (when (and element (not (.-disabled element)))
                         element)))
                   element-ids)
             .focus))))
