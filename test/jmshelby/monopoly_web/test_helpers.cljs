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
  [:run/start :run/stop :run/prepare :playback/start :playback/stop :storage/write :navigate :focus :page/reload])

(def autoplay?
  "Whether a game may start playing by itself."
  (atom true))

(def stubbed-effects
  "A fixture that keeps events from doing anything."
  {:before (fn []
             (reset! effects [])
             (reset! autoplay? true)
             (re-frame/reg-cofx :autoplay? #(assoc % :autoplay? @autoplay?))
             (doseq [effect browser-effects]
               (re-frame/reg-fx effect #(swap! effects conj [effect %]))))
   :after  (fn []
             (re-frame/clear-cofx :autoplay?)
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
  game that went on too long."
  [& ids]
  (vec (for [id ids]
         {:winner id :has-winner (some? id) :hit-failsafe (nil? id) :seed 7
          :winner-id ({"a" "A" "b" "B" "c" "C"} id) :winner-profile ({"a" :shark "b" :shark "c" :steady} id)
          :seats ["a" "b" "c"] :seat-profiles [:shark :shark :steady]
          :active-player-count (if id 1 2) :turn-count (if id 120 700) :transaction-count 500
          :has-auctions true :auction-initiated-count 3 :auction-completed-count 3 :auction-passed-count 0
          :property-declined-auction-count 3 :bankruptcy-auction-count 0
          :purchase-count 20 :sample-auctions [] :building-scarcity quiet-building})))

;; ======= A recorded game =====================

(def recording
  "A made-up game of four turns between Leo, Maya and Nina, which Nina wins."
  {:seed    7
   :players [{:id "a" :name "Leo" :color 1 :strategy :shark :settings {}}
             {:id "b" :name "Maya" :color 0 :strategy :steady :settings {}}
             {:id "c" :name "Nina" :color 5 :strategy :cautious :settings {}}]
   :boards  [{:baltic-ave {:player 0 :houses 0}}
             {:baltic-ave {:player 2 :houses 3}}]
   :frames  [{:tx 3 :player 0 :cells [3 0 0] :cash [1440 1500 1500] :worth [1470 1500 1500]
              :out #{} :jail #{} :owners 0 :headline 1}
             {:tx 4 :player 1 :cells [3 5 0] :cash [1440 1500 1500] :worth [1470 1500 1500]
              :out #{} :jail #{} :owners 0 :headline 2}
             {:tx 7 :player 2 :cells [3 5 3] :cash [1440 0 2900] :worth [1470 0 2900]
              :out #{1} :jail #{} :owners 0 :headline 4}
             {:tx 9 :player 0 :cells [3 5 3] :cash [0 0 4400] :worth [0 0 5102]
              :out #{0 1} :jail #{} :owners 1 :headline 5}]
   :moves   [[2 3] [4 5] [6 3] [8 3]]
   :log     [{:tx 2 :frame 0 :text "Leo rolls 3 and moves to Baltic Ave" :moment nil}
             {:tx 3 :frame 0 :text "Leo buys Baltic Ave for $60" :moment nil}
             {:tx 4 :frame 1 :text "Maya rolls 5 and moves to Reading Railroad" :moment nil}
             {:tx 6 :frame 2 :text "Nina rolls 3 and moves to Baltic Ave" :moment nil}
             {:tx 7 :frame 2 :text "Maya goes bankrupt to the bank" :moment :bankruptcy}
             {:tx 9 :frame 3 :text "Leo goes bankrupt to Nina" :moment :bankruptcy}]
   :numbers [{:title "The game" :rows [["Turns" "4"]]}
             {:title "Bankruptcies" :rows [["Maya" "To the bank"] ["Leo" "To Nina"]]}]
   :outcome {:status :won :winner "c" :message nil}})
