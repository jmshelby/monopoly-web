(ns jmshelby.monopoly-web.decisions-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [jmshelby.monopoly.core :as core]
   [jmshelby.monopoly-web.decisions :as decisions]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.strategies :as strategies]))

(def paid {:status :paid :house-count 0})

(def game
  "A is playing and owns both dark blues. C is out of the game."
  (-> (core/init-game-state [:steady :steady :steady])
      (assoc-in [:players 0 :properties] {:boardwalk  paid
                                          :park-place paid
                                          :baltic-ave {:status :mortgaged :house-count 0}})
      (assoc-in [:players 1 :properties] {:oriental-ave paid})
      (assoc-in [:players 2 :status] :bankrupt)))

(def built
  "The same, with a house on Boardwalk."
  (assoc-in game [:players 0 :properties :boardwalk :house-count] 1))

(def turn {:actions-available #{:roll :done :trade-proposal}})

(defn- hint
  ([method params decision] (hint game method params decision))
  ([game method params decision]
   (decisions/problem game "A" method params decision)))

(deftest missing-actions
  (doseq [method   [:take-turn :raise-funds :auction-bid :trade-proposal]
          decision [nil 42 "roll" :roll {} {:action nil} [:action :roll] '(:action :roll) (range 3) #js {:action "roll"} inc]]
    (is (= "It needs an :action." (hint method turn decision)))))

(deftest unknown-actions
  (doseq [action [:fly "roll" :jail/bail :buy]]
    (is (= "Right now :action can be :done, :roll or :trade-proposal."
           (hint :take-turn turn {:action action}))))
  (is (= "Right now :action can be :roll." (hint :take-turn {:actions-available #{:roll}} {:action :fly})))
  (is (= "Right now :action can be :accept or :decline." (hint :trade-proposal {} {:action :yes})))
  (is (= "Right now :action can be :bid or :decline." (hint :auction-bid {:required-bid 10} {:action :pass})))
  (is (= "Right now :action can be :mortgage-property or :sell-house." (hint :raise-funds {:amount 9} {:action :none}))))

(deftest allowed-actions
  (doseq [action [:done :roll]]
    (is (nil? (hint :take-turn turn {:action action}))))
  (is (nil? (hint :take-turn {:actions-available #{:done :jail/roll}} {:action :jail/roll})))
  (doseq [action [:accept :decline]]
    (is (nil? (hint :trade-proposal {} {:action action})))))

(deftest properties-in-a-turn
  (testing "what the engine allows, even if :actions-available leaves it out"
    (is (nil? (hint :take-turn turn {:action :buy-house :property-name :boardwalk})))
    (is (nil? (hint :take-turn turn {:action :mortgage-property :property-name :boardwalk})))
    (is (nil? (hint :take-turn turn {:action :unmortgage-property :property-name :baltic-ave})))
    (is (nil? (hint built :take-turn turn {:action :sell-house :property-name :boardwalk}))))
  (testing "no property"
    (doseq [action [:buy-house :sell-house :mortgage-property :unmortgage-property]]
      (is (= "It needs a :property-name." (hint :take-turn turn {:action action})))))
  (testing "not that property"
    (doseq [[action property text]
            [[:buy-house :oriental-ave "You can't buy a house on that property right now."]
             [:buy-house "boardwalk" "You can't buy a house on that property right now."]
             [:buy-house :nowhere "You can't buy a house on that property right now."]
             [:sell-house :park-place "You can't sell a house on that property right now."]
             [:mortgage-property :boardwalk "You can't mortgage that property right now."]
             [:mortgage-property :baltic-ave "You can't mortgage that property right now."]
             [:unmortgage-property :park-place "You can't unmortgage that property right now."]]]
      (is (= text (hint built :take-turn turn {:action action :property-name property}))))
    (is (= "You can't unmortgage that property right now."
           (hint (assoc-in game [:players 0 :cash] 32) :take-turn turn
                 {:action :unmortgage-property :property-name :baltic-ave})))))

(deftest raising-funds
  (is (nil? (hint :raise-funds {:amount 9} {:action :mortgage-property :property-name :boardwalk})))
  (is (nil? (hint built :raise-funds {:amount 9} {:action :sell-house :property-name :boardwalk})))
  (is (= "It needs a :property-name." (hint :raise-funds {:amount 9} {:action :sell-house})))
  (is (= "You can't mortgage that property right now."
         (hint :raise-funds {:amount 9} {:action :mortgage-property :property-name :oriental-ave})))
  (testing "for the player who has to pay, whoever's turn it is"
    (is (nil? (decisions/problem game "B" :raise-funds {:amount 9}
                                 {:action :mortgage-property :property-name :oriental-ave})))))

(defn- offer [to asking offering]
  {:action :trade-proposal :trade/to-player to :trade/asking asking :trade/offering offering})

(deftest offering-trades
  (doseq [[asking offering] [[{:properties #{:oriental-ave}} {:cash 100}]
                             [{:cash 50} {:properties [:boardwalk] :cards #{}}]
                             [nil {:cash 1500}]
                             [{:cash 0} {:cash 0}]
                             [() (list [:cash 50])]
                             [{:cash 10.5} {}]]]
    (is (nil? (hint :take-turn turn (offer "B" asking offering)))))
  (is (= "It needs a :trade/to-player." (hint :take-turn turn {:action :trade-proposal})))
  (doseq [nobody ["Z" :B 1]]
    (is (= "There's no player with that :trade/to-player." (hint :take-turn turn (offer nobody {} {:cash 1})))))
  (testing "a bankrupt player can still own something, so the engine allows it"
    (is (nil? (hint :take-turn turn (offer "C" {} {:cash 1})))))
  (doseq [side [{:cash 1501} {:cash -1} {:cash -0.5 :properties #{}} {:cash ##NaN} {:cash "100"} {:cash :all} {:money 5} {:cards #{:luck}}
                {:properties #{:nowhere}} {:properties :oriental-ave} 5 '(:cash 5)
                [] (list [:cash -50]) (list [:cash "7"])]]
    (is (= "The other player can't trade what's in :trade/asking." (hint :take-turn turn (offer "B" side {}))))
    (is (= "You can't trade what's in :trade/offering." (hint :take-turn turn (offer "B" {} side)))))
  (is (= "You can't trade what's in :trade/offering."
         (hint built :take-turn turn (offer "B" {} {:properties #{:boardwalk}})))))

(deftest trading-cards
  (let [card  {:deck :chance :card/effect :retain :card.retain/use :bail}
        game  (-> game
                  (assoc-in [:players 0 :cards] #{card})
                  (assoc-in [:players 1 :cards] #{card}))
        cards {:cards #{card}}]
    (is (nil? (hint game :take-turn turn (offer "B" cards {:cards nil}))))
    (is (nil? (hint game :take-turn turn (offer "B" {} cards))))
    (testing "no cards at all can be written in any way"
      (doseq [none [[] () #{} nil]]
        (is (nil? (hint game :take-turn turn (offer "B" {:cards none} {:cash 1}))))
        (is (nil? (hint game :take-turn turn (offer "B" {:cash 1} (list [:cards none])))))))
    (testing "anything but a set breaks the engine when the card is used"
      (doseq [loose [(list card) [card] (filter some? [card]) card]
              side  [{:cards loose} (list [:cards loose])]]
        (is (= "The :cards in :trade/asking have to be a set." (hint game :take-turn turn (offer "B" side {}))))
        (is (= "The :cards in :trade/offering have to be a set." (hint game :take-turn turn (offer "B" {} side))))))))

(deftest bids
  (let [params {:required-bid 110}]
    (doseq [bid [110 110.5 111 1500]]
      (is (nil? (hint :auction-bid params {:action :bid :bid bid}))))
    (is (nil? (hint :auction-bid params {:action :decline})))
    (doseq [bid [nil ##NaN ##Inf 109 109.5 1500.5 1501 "120" :all [120] true]]
      (is (= "The :bid has to be a number, at least :required-bid and no more than your cash."
             (hint :auction-bid params {:action :bid :bid bid}))))))

(deftest acquiring-mortgaged-properties
  (let [params {:properties {:baltic-ave {} :oriental-ave {}}}]
    (doseq [decision [{:baltic-ave :pay-interest :oriental-ave :pay-mortgage}
                      [[:baltic-ave :pay-interest] '(:oriental-ave :pay-mortgage)]
                      (for [property [:baltic-ave :oriental-ave]] [property :pay-interest])
                      {:baltic-ave :pay-interest}
                      {}
                      nil]]
      (is (nil? (hint :acquisition params decision))))
    (doseq [decision [{:baltic-ave :keep} {:boardwalk :pay-interest} {:action :pay-interest} :pay-interest 5]]
      (is (= "It needs :pay-mortgage or :pay-interest for each property in :properties."
             (hint :acquisition params decision))))))

(deftest anything-but-buy-leaves-the-property
  (doseq [decision [nil {:action :buy} {:action :maybe} 5]]
    (is (nil? (hint :property-option {} decision)))))

(deftest built-in-strategies-never-have-a-problem
  (doseq [{:keys [id]} (strategies/entries)]
    (let [decide   (strategies/decide-fn id {})
          problems (atom [])
          players  [{:id "a" :strategy :custom} {:id "b" :strategy :shark} {:id "c" :strategy :impulsive}]
          game     (play/play-game players 1
                                   (fn [game player-id method params]
                                     (let [decision (decide game player-id method params)]
                                       (when-let [text (decisions/problem game player-id method params decision)]
                                         (swap! problems conj [method decision text]))
                                       decision)))]
      (is (not (:had-exception game)))
      (is (= [] @problems)))))
