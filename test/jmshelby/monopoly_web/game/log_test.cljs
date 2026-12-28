(ns jmshelby.monopoly-web.game.log-test
  (:require
   [cljs.test :refer [are deftest is testing]]
   [clojure.string :as str]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly-web.game.log :as log]
   [jmshelby.monopoly-web.game.recording-test :refer [games]]))

(def ^:private players
  [{:id "1" :name "Leo"} {:id "2" :name "Omar"} {:id "3" :name "Nina"}])

(defn- state [txs]
  {:status       :playing
   :board        defs/board
   :players      (for [id ["A" "B" "C"]]
                   {:id id :status :playing :cash 1500 :properties {} :cards #{}})
   :transactions (vec txs)})

(defn- entries
  ([txs] (entries txs []))
  ([txs monopolies] (log/entries (state txs) players monopolies)))

(defn- texts [& txs]
  (map :text (entries txs)))

(defn- card [text]
  (first (filter #(= text (:text %)) (:cards defs/board))))

(defn- repair-payments
  "What the engine records for a repair card that costs $25 a house and $100 a hotel."
  [houses hotels]
  (map (fn [multiplier amount]
         {:type :payment :from "A" :to :bank :reason :card :amount amount
          :card {:card/effect :pay :card.cash/multiplier multiplier}})
       [:house/count :hotel/count]
       [(* 25 houses) (* 100 hotels)]))

(deftest log-reads-like-sentences
  (doseq [{:keys [recording]} @games
          {:keys [text]}      (:log recording)
          :let [unquoted (-> text (str/replace #"\".*\"" "") (str/replace "B&O" "BO"))]]
    (is (not (re-find #"MONOPOLY FORMED|!!!|\*|\{|\[|:\w|undefined|null|NaN" text)) text)
    (is (not (re-find #"\b[A-F]\b" unquoted)) text)
    (is (not (re-find #"\b(st|ave|place|chance|chest|railroad|works|gardens)\b" unquoted)) text)
    (is (not (re-find #"\b1 \w+s\b|\$0\b|  " unquoted)) text)
    (is (re-find #"^(Leo|Maya|Nina|Omar|Nobody|The bank) " text) text)))

(deftest rolls
  (are [text txs] (= [text] (map :text (entries txs)))
    "Leo rolls 7 and moves to Chance"
    [{:type :roll :player "A" :roll [3 4]}
     {:type :move :driver :dice :player "A" :before-cell 0 :after-cell 7}]

    "Leo rolls 4 and moves to Income Tax (rolled double)"
    [{:type :roll :player "A" :roll [2 2]}
     {:type :move :driver :dice :player "A" :before-cell 0 :after-cell 4}]

    "Leo rolls 3 and moves to Jail, just visiting"
    [{:type :roll :player "A" :roll [1 2]}
     {:type :move :driver :dice :player "A" :before-cell 7 :after-cell 10}]

    "Leo rolls 10, lands on Go to Jail and is sent to jail"
    [{:type :roll :player "A" :roll [5 5]}
     {:type :move :driver :dice :player "A" :before-cell 20 :after-cell 30}
     {:type :move :driver :incarceration :cause [:cell :go-to-jail] :player "A" :before-cell 30 :after-cell 10}]

    "Leo rolls a third double and goes to jail"
    [{:type :roll :player "A" :roll [2 2]}
     {:type :move :driver :incarceration :cause [:roll :double 3] :player "A" :before-cell 5 :after-cell 10}]

    "Leo rolls 2 and 3 in jail, no double"
    [{:type :roll :player "A" :roll [2 3]}]))

(deftest leaving-jail
  (is (= ["Leo gets out of jail with a double 3" "Leo rolls 6 and moves to St. James Place (rolled double)"]
         (texts {:type :bail :player "A" :means [:roll :double [3 3]]}
                {:type :roll :player "A" :roll [3 3]}
                {:type :move :driver :dice :player "A" :before-cell 10 :after-cell 16})))
  (is (= ["Leo pays $50 bail to get out of jail" "Omar uses a Get Out of Jail Free card"]
         (texts {:type :bail :player "A" :means [:cash 50]}
                {:type :bail :player "B" :means [:card :chance]}))))

(deftest cards
  (is (= ["Leo draws a card: \"Go to Jail. Go directly to Jail, do not pass Go, do not collect $200\""
          "Leo goes to jail"]
         (texts {:type :card-draw :player "A"
                 :card (card "Go to Jail. Go directly to Jail, do not pass Go, do not collect $200")}
                {:type :move :driver :incarceration :cause [:card :go-to-jail] :player "A"
                 :before-cell 7 :after-cell 10})))
  (is (= ["Leo draws a card: \"Advance to Go (Collect $200)\"" "Leo moves from Community Chest to Go"
          "Leo collects $200 for passing Go"]
         (texts {:type :card-draw :player "A" :card (card "Advance to Go (Collect $200)")}
                {:type :move :driver :card :player "A" :before-cell 2 :after-cell 0}
                {:type :payment :from :bank :to "A" :amount 200 :reason :allowance}))))

(deftest payments
  (is (= ["Leo pays $15 to the bank"]
         (texts {:type :payment :from "A" :to :bank :amount 15 :reason :card :card (card "Speeding fine $15")})))
  (is (= ["Leo collects $50 from the bank"]
         (texts {:type :payment :from :bank :to "A" :amount 50 :reason :card
                 :card (card "Bank pays you dividend of $50")})))
  (is (= ["Leo pays $100 tax to the bank"]
         (texts {:type :payment :from "A" :to :bank :amount 100 :reason :tax})))
  (testing "rent"
    (are [text moment amount]
         (= [{:tx 1 :text text :moment moment}]
            (entries [{:type :payment :from "A" :to "B" :amount amount :reason :rent}]))
      "Leo pays $299 rent to Omar"   nil   299
      "Leo pays $300 rent to Omar"   :rent 300
      "Leo pays $1,100 rent to Omar" :rent 1100)))

(deftest repair-cards
  (is (= ["Leo pays $200 to the bank (card)"] (apply texts (repair-payments 0 2))))
  (is (= ["Leo pays $325 to the bank (card)"] (apply texts (repair-payments 5 2))))
  (is (= ["Leo pays $50 to the bank (card)"] (apply texts (repair-payments 2 0))))
  (is (= ["Leo has no houses or hotels to pay for"] (apply texts (repair-payments 0 0))))
  (testing "a payment for hotels that has to wait for more cash"
    (let [[houses hotels] (repair-payments 0 1)]
      (is (= ["Leo has no houses to pay for" "Leo mortgages Baltic Ave for $30" "Leo pays $100 to the bank (card)"]
             (texts houses {:type :mortgage-property :player "A" :property :baltic-ave :proceeds 30} hotels)))))
  (testing "nothing for the hotels once the houses have bankrupted the player"
    (let [[_ hotels] (repair-payments 0 0)]
      (is (= [[1 "Leo goes bankrupt to the bank"]
              [2 "The bank puts Baltic Ave up for auction"]
              [4 "Nobody bids for Baltic Ave, so the bank keeps it"]
              [5 "Omar pays $100 tax to the bank"]]
             (map (juxt :tx :text)
                  (entries [{:type :bankruptcy :player "A" :to :bank :cash 0 :properties {:baltic-ave {}}}
                            {:type :auction-initiated :property :baltic-ave :bankrupted-by "A" :reason :bankruptcy}
                            {:type :auction-passed :property :baltic-ave :participants ["B" "C"]}
                            hotels
                            {:type :payment :from "B" :to :bank :amount 100 :reason :tax}])))))))

(deftest buildings
  (let [build (fn [kind property price]
                {:type :purchase-house :player "A" :property property :price price :building-type kind})
        sell  (fn [kind property proceeds]
                {:type :sell-house :player "A" :property property :proceeds proceeds :building-type kind})]
    (is (= ["Leo builds a house on Baltic Ave for $50"] (texts (build :house :baltic-ave 50))))
    (is (= ["Leo builds a hotel on Boardwalk for $200"] (texts (build :hotel :boardwalk 200))))
    (is (= ["Leo builds 2 houses on the light blue group for $100"]
           (texts (build :house :oriental-ave 50) (build :house :vermont-ave 50))))
    (is (= ["Leo builds 1 house and 1 hotel on the orange group and 2 hotels on the blue group for $1,000"]
           (texts (build :house :new-york-ave 200) (build :hotel :tennessee-ave 200)
                  (build :hotel :park-place 300) (build :hotel :boardwalk 300))))
    (is (= ["Leo sells a house on Baltic Ave for $25"] (texts (sell :house :baltic-ave 25))))
    (is (= ["Leo sells a hotel on Boardwalk for $100"] (texts (sell :hotel :boardwalk 100))))
    (is (= ["Leo sells 1 house and 1 hotel on the brown group for $50"]
           (texts (sell :hotel :baltic-ave 25) (sell :house :mediterranean-ave 25))))
    (is (= ["Leo sells all houses and hotels for $300"]
           (texts {:type :liquidate-assets :player "A" :proceeds 300})))))

(deftest mortgages
  (is (= ["Leo mortgages B&O Railroad for $100"]
         (texts {:type :mortgage-property :player "A" :property :b&o-railroad :proceeds 100})))
  (is (= ["Leo mortgages 2 properties (Park Place, St. James Place) for $265"]
         (texts {:type :mortgage-property :player "A" :property :park-place :proceeds 175}
                {:type :mortgage-property :player "A" :property :st-james-place :proceeds 90})))
  (is (= ["Leo lifts the mortgage on Park Place for $193"]
         (texts {:type :unmortgage-property :player "A" :property :park-place :cost 193})))
  (is (= ["Leo lifts the mortgages on Park Place and Baltic Ave for $226"]
         (texts {:type :unmortgage-property :player "A" :property :park-place :cost 193}
                {:type :unmortgage-property :player "A" :property :baltic-ave :cost 33})))
  (is (= ["Leo gets Park Place from Omar and pays $193 to lift its mortgage"
          "Leo gets Baltic Ave from Omar, still mortgaged, and pays $3 interest"]
         (texts {:type :acquisition :to-player "A" :from-player "B" :property :park-place
                 :acquisition-style [:mortgaged :pay-mortgage] :mortgage-final-fee 193}
                {:type :acquisition :to-player "A" :from-player "B" :property :baltic-ave
                 :acquisition-style [:mortgaged :pay-interest] :mortgage-final-fee 3}))))

(deftest purchases-and-auctions
  (is (= ["Leo buys Baltic Ave for $60"]
         (texts {:type :purchase :player "A" :property :baltic-ave :price 60})))
  (is (= ["Leo doesn't buy Boardwalk, so it goes to auction" "Nina wins Boardwalk for $300 at auction"]
         (texts {:type :auction-initiated :property :boardwalk :declined-by "A" :reason :property-declined
                 :starting-bid 10 :participant-count 3}
                {:type :auction-completed :property :boardwalk :winner "C" :winning-bid 300
                 :participants ["A" "B" "C"]})))
  (is (= ["The bank puts Boardwalk up for auction" "Nobody bids for Boardwalk, so the bank keeps it"]
         (texts {:type :auction-initiated :property :boardwalk :bankrupted-by "A" :reason :bankruptcy
                 :starting-bid 10 :participant-count 2}
                {:type :auction-passed :property :boardwalk :participants ["B" "C"]}))))

(deftest trades
  (let [trade (fn [status] {:type :trade :status status :from "A" :to "B"
                            :asking {:properties #{:park-place}} :offering {:cash 100}})]
    (is (= ["Leo proposes a trade to Omar" "Omar declines a trade from Leo" "Omar accepts a trade from Leo"]
           (texts (trade :proposal) (trade :decline) (trade :accept))))))

(deftest bankruptcies
  (let [bankrupt {:type :bankruptcy :player "B" :to "A" :cash 12 :cash-from-assets 1000
                  :properties {:baltic-ave {} :park-place {}}}]
    (are [text tx] (= [{:tx 1 :text text :moment :bankruptcy}] (entries [tx]))
      "Omar goes bankrupt to Leo, who gets $1,012 and 2 properties"
      bankrupt
      "Omar goes bankrupt to Leo, who gets 1 property"
      (assoc bankrupt :cash 0 :cash-from-assets 0 :properties {:baltic-ave {}})
      "Omar goes bankrupt to Leo"
      (assoc bankrupt :cash 0 :cash-from-assets 0 :properties {})
      "Omar goes bankrupt to the bank"
      {:type :bankruptcy :player "B" :to :bank :cash 6 :properties {:baltic-ave {}}})))

(deftest completed-groups
  (are [entry txs monopolies] (= [entry] (entries txs monopolies))
    {:tx 1 :text "Nina buys Baltic Ave for $60 and completes the brown group" :moment :monopoly}
    [{:type :purchase :player "C" :property :baltic-ave :price 60}]
    [{:tx 1 :player "3" :group :brown}]

    {:tx 1 :text "Leo completes the orange group in a trade with Omar" :moment :monopoly}
    [{:type :trade :status :accept :from "B" :to "A" :asking {} :offering {:properties #{:new-york-ave}}}]
    [{:tx 1 :player "1" :group :orange}]

    {:tx 1 :text "Omar completes the light blue group in a trade with Leo" :moment :monopoly}
    [{:type :trade :status :accept :from "B" :to "A" :asking {:properties #{:vermont-ave}} :offering {}}]
    [{:tx 1 :player "2" :group :light-blue}]

    {:tx   1 :moment :monopoly
     :text "Omar completes the red group and Leo completes the orange and blue groups in a trade"}
    [{:type :trade :status :accept :from "B" :to "A"
      :asking {:properties #{:indiana-ave}} :offering {:properties #{:new-york-ave :boardwalk}}}]
    [{:tx 1 :player "1" :group :orange} {:tx 1 :player "2" :group :red} {:tx 1 :player "1" :group :blue}]

    {:tx 1 :text "Leo wins Boardwalk for $300 at auction and completes the blue group" :moment :monopoly}
    [{:type :auction-completed :property :boardwalk :winner "A" :winning-bid 300 :participants ["A" "B"]}]
    [{:tx 1 :player "1" :group :blue}]

    {:tx 1 :text "Omar goes bankrupt to Leo, who completes the red and green groups" :moment :bankruptcy}
    [{:type :bankruptcy :player "B" :to "A" :cash 12 :cash-from-assets 0 :properties {:indiana-ave {} :pacific-ave {}}}]
    [{:tx 1 :player "1" :group :red} {:tx 1 :player "1" :group :green}])

  (testing "the engine's own idea of a new monopoly isn't used"
    (is (= [["Leo buys Baltic Ave for $60" nil] ["Leo buys Mediterranean Ave for $60" nil]]
           (map (juxt :text :moment)
                (entries [{:type :purchase :player "A" :property :baltic-ave :price 60}
                          {:type :purchase :player "A" :property :mediterranean-ave :price 60}]))))
    (is (= ["Leo buys Baltic Ave for $60" "Leo accepts a trade from Omar"]
           (texts {:type :purchase :player "A" :property :baltic-ave :price 60}
                  {:type :trade :status :accept :from "B" :to "A"
                   :asking {} :offering {:properties #{:mediterranean-ave}}})))))

(deftest entries-count-transactions
  (is (= [[2 "Leo rolls 3 and moves to Baltic Ave"]
          [3 "Leo buys Baltic Ave for $60"]
          [5 "Leo pays $325 to the bank (card)"]
          [6 "Omar pays $100 tax to the bank"]]
         (map (juxt :tx :text)
              (entries (concat [{:type :roll :player "A" :roll [1 2]}
                                {:type :move :driver :dice :player "A" :before-cell 0 :after-cell 3}
                                {:type :purchase :player "A" :property :baltic-ave :price 60}]
                               (repair-payments 5 2)
                               [{:type :payment :from "B" :to :bank :amount 100 :reason :tax}])))))
  (is (= [] (entries []))))

(deftest names-exactly-as-typed
  (let [names   ["boardwalk" "*Leo*" "B" "$&" "$1000" "[ 1] :bank"]
        seats   ["A" "B" "C" "D" "E" "F"]
        players (map (fn [name] {:id (str "id " name) :name name}) names)
        state   (assoc (state (for [seat seats
                                    tx   [{:type :payment :from seat :to "A" :amount 1100 :reason :rent}
                                          {:type :purchase :player seat :property :boardwalk :price 400}
                                          {:type :bankruptcy :player "A" :to seat :cash 0 :properties {}}]]
                                tx))
                       :players (for [seat seats]
                                  {:id seat :status :playing :cash 0 :properties {} :cards #{}}))]
    (is (= (mapcat (fn [name]
                     [(str name " pays $1,100 rent to boardwalk")
                      (str name " buys Boardwalk for $400")
                      (str "boardwalk goes bankrupt to " name)])
                   names)
           (map :text (log/entries state players []))))))
