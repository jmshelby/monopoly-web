(ns jmshelby.monopoly-web.decisions
  "Finds what's wrong with a decision made by Lab code."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly.trade :as trade]
   [jmshelby.monopoly.util :as util]))

;; Workaround for a core issue: the engine rarely says what's wrong with a bad decision,
;; and it carries some of them out, such as a bid that isn't a number or a trade of
;; negative cash.
;; https://github.com/jmshelby/monopoly/issues/51
;; https://github.com/jmshelby/monopoly/issues/52
;; https://github.com/jmshelby/monopoly/issues/53

(defn- works? [f & args]
  (try
    (boolean (apply f args))
    (catch :default _ false)))

(defn- action-problem [allowed action]
  (cond
    (nil? action)
    "It needs an :action."

    (not (contains? allowed action))
    (let [options (sort allowed)]
      (str "Right now :action can be "
           (when (next options) (str (str/join ", " (butlast options)) " or "))
           (last options) "."))))

(defn- property-problem [game-state player {:keys [action property-name]}]
  ;; Tried out, because :actions-available doesn't say which properties are
  ;; allowed, and can leave out :buy-house when it is
  (let [[verb allowed?]
        (case action
          :buy-house           ["buy a house on" (works? util/apply-house-purchase game-state property-name)]
          :sell-house          ["sell a house on" (works? util/apply-house-sale game-state player property-name)]
          :mortgage-property   ["mortgage" (works? util/apply-property-mortgage game-state player property-name)]
          :unmortgage-property ["unmortgage" (works? util/apply-property-unmortgage game-state player property-name)])]
    (cond
      (nil? property-name) "It needs a :property-name."
      (not allowed?)       (str "You can't " verb " that property right now."))))

(defn- side-of-trade
  "One side of a trade as the engine reads it. Throws if it can't be read."
  [resources]
  (merge {} resources))

(defn- loose-cards?
  "The engine accepts these, but can't use the cards later."
  [resources]
  (works? #(let [{:keys [cards]} (side-of-trade resources)]
             (not (or (empty? cards) (set? cards))))))

(defn- can-trade? [player resources]
  (works? #(let [{:keys [cash]} (side-of-trade resources)]
             (and (or (nil? cash)
                      (and (js/Number.isFinite cash) (<= 0 cash)))
                  (trade/validate-side player resources)))))

(defn- trade-problem [game-state player {:trade/keys [to-player asking offering]}]
  (let [other (util/player-by-id game-state to-player)]
    (cond
      (nil? to-player)                   "It needs a :trade/to-player."
      (nil? other)                       "There's no player with that :trade/to-player."
      (loose-cards? asking)              "The :cards in :trade/asking have to be a set."
      (loose-cards? offering)            "The :cards in :trade/offering have to be a set."
      (not (can-trade? other asking))    "The other player can't trade what's in :trade/asking."
      (not (can-trade? player offering)) "You can't trade what's in :trade/offering.")))

(defn- bid-problem [{:keys [cash]} {:keys [required-bid]} {:keys [bid]}]
  (when-not (and (js/Number.isFinite bid)
                 (<= required-bid bid cash))
    "The :bid has to be a number, at least :required-bid and no more than your cash."))

(defn- acquisition-problem [{:keys [properties]} decision]
  (when-not (works? every?
                    (fn [[property choice]]
                      (and (contains? properties property)
                           (#{:pay-mortgage :pay-interest} choice)))
                    decision)
    "It needs :pay-mortgage or :pay-interest for each property in :properties."))

(defn problem
  "Why the engine can't properly carry out this decision, or nil if it can."
  [game-state player-id method params decision]
  (let [player (util/player-by-id game-state player-id)
        action (:action decision)]
    (case method
      :take-turn
      (case action
        (:buy-house :sell-house :mortgage-property :unmortgage-property)
        (property-problem game-state player decision)

        :trade-proposal
        (trade-problem game-state player decision)

        (action-problem (:actions-available params) action))

      :raise-funds
      (or (action-problem #{:sell-house :mortgage-property} action)
          (property-problem game-state player decision))

      :auction-bid
      (or (action-problem #{:bid :decline} action)
          (when (= :bid action)
            (bid-problem player params decision)))

      :trade-proposal
      (action-problem #{:accept :decline} action)

      :acquisition
      (acquisition-problem params decision)

      ;; In :property-option, anything but :buy is a no
      nil)))
