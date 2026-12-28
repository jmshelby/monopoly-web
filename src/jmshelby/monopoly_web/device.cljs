(ns jmshelby.monopoly-web.device
  "What the visitor's device can handle.")

(defn touch?
  "Whether it's a phone or tablet. Those have less memory, and get hot."
  []
  (and (exists? js/matchMedia)
       (.-matches (js/matchMedia "(pointer: coarse)"))))

(defn games-to-pick
  "How many games a showdown can have. The last is the most for any run."
  [touch?]
  (if touch?
    [25 100 250 500 1000 2500]
    [25 100 250 1000 2500 5000 10000]))

(defn max-games []
  (peek (games-to-pick (touch?))))
