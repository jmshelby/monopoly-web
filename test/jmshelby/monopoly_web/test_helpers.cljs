(ns jmshelby.monopoly-web.test-helpers
  "For testing events and screens in Node."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [reagent.dom.server :refer [render-to-static-markup]]
   [jmshelby.monopoly-web.game.results-test :refer [quiet-building]]))

;; ======= Effects =============================

(def effects
  "What events have asked for, as [effect value]."
  (atom []))

(def ^:private browser-effects
  [:run/start :run/stop :run/prepare :storage/write :navigate :focus])

(def stubbed-effects
  "A fixture that keeps events from doing anything."
  {:before (fn []
             (reset! effects [])
             (doseq [effect browser-effects]
               (re-frame/reg-fx effect #(swap! effects conj [effect %]))))
   :after  (fn []
             (run! re-frame/clear-fx browser-effects))})

;; ======= Subscriptions and screens ===========

(defn- reacting
  "f's value, worked out the way it is on the page, where subscriptions work."
  [f]
  (let [value (r/track! f)]
    (try
      @value
      (finally (r/dispose! value)))))

(defn subscribed [& query]
  (reacting #(deref (re-frame/subscribe (vec query)))))

(defn render [component]
  (reacting #(render-to-static-markup component)))

(defn all
  "What the pattern's group matched, each time it's found."
  [pattern text]
  (map second (re-seq pattern text)))

;; ======= Results =============================

(defn wins
  "The result of a game for each of these players, as its winner. No id is a
  game without a winner."
  [& ids]
  (vec (for [id ids]
         {:winner id :has-winner (some? id) :winner-id "A" :winner-profile :shark
          :seats ["a" "b" "c"] :seat-profiles [:shark :shark :steady]
          :active-player-count (if id 1 2) :turn-count 120 :transaction-count 500
          :has-auctions true :auction-initiated-count 3 :auction-completed-count 3 :auction-passed-count 0
          :property-declined-auction-count 3 :bankruptcy-auction-count 0
          :purchase-count 20 :sample-auctions [] :building-scarcity quiet-building})))
