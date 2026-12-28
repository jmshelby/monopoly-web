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

;; What moves a watched game along, or nil
(defonce ^:private playback (atom nil))

(defn- stop-playback! []
  (js/clearInterval @playback))

(re-frame/reg-fx
 :playback/start
 (fn [turns-per-second]
   (stop-playback!)
   (reset! playback (js/setInterval #(re-frame/dispatch [::events/tick])
                                    (/ 1000 turns-per-second)))))

(re-frame/reg-fx
 :playback/stop
 stop-playback!)

;; Nobody would see a game that plays on a hidden page
(defonce ^:private pause-when-hidden
  (js/document.addEventListener "visibilitychange"
                                #(when js/document.hidden
                                   (re-frame/dispatch [::events/page-hidden]))))

(re-frame/reg-cofx
 :autoplay?
 (fn [cofx]
   (assoc cofx :autoplay? (not (or js/document.hidden
                                   (.-matches (js/matchMedia "(prefers-reduced-motion: reduce)")))))))

(re-frame/reg-fx
 :storage/write
 (fn [[key data]]
   (storage/write-edn! key data)))

;; The Lab can be open in several tabs, which would overwrite each other's code
(defonce ^:private follow-other-tabs
  (js/window.addEventListener "storage"
                              #(when (= events/code-key (.-key ^js %))
                                 (re-frame/dispatch [::events/code-changed-elsewhere
                                                     (storage/read-edn events/code-key)]))))

(re-frame/reg-fx
 :page/reload
 (fn [_]
   (js/location.reload)))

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
