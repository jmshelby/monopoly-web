(ns jmshelby.monopoly-web.game.play
  "Plays one game for a Showdown or the Lab, and keeps only what the
  results need: plain data that can be sent between threads."
  (:require
   [jmshelby.monopoly.core :as core]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly.simulation :as sim]
   [jmshelby.monopoly-web.strategies :as strategies]))

(def max-steps 1500)

(defn spec
  "The engine's version of a player. custom-fn decides for a player whose
  strategy is :custom."
  [{:keys [strategy settings]} custom-fn]
  {:profile  strategy
   :function (if (= :custom strategy)
               custom-fn
               (strategies/decide-fn strategy settings))})

(defn- compact
  "The engine's analysis of a game without its long lists, plus who won
  and who sat where. seats are the player ids in playing order."
  [game seats]
  (let [analysis (sim/analyze-game-outcome game)
        ;; The engine only knows players by seat letter
        seat->id (zipmap (map :id (:players game)) seats)]
    (-> analysis
        (dissoc :auction-initiated-transactions
                :auction-completed-transactions
                :auction-passed-transactions
                :property-declined-auctions
                :bankruptcy-auctions)
        (assoc :seats           seats
               :winner          (seat->id (:winner-id analysis))
               ;; A turn is a roll of the dice, as in the engine's game summary
               :turn-count      (count (filter #(= :roll (:type %)) (:transactions game)))
               :sample-auctions (vec (for [{:keys [property winner winning-bid participants]}
                                           (take 3 (:auction-completed-transactions analysis))]
                                       {:property     property
                                        :winner       (seat->id winner)
                                        :winning-bid  winning-bid
                                        :participants (mapv seat->id participants)}))))))

;; Whether a player is being asked something. Shared by all games, because Lab
;; code can keep the functions of players from an earlier game.
(def ^:private deciding? (volatile! false))

(defn- calling-on-turn
  "This player, calling on-turn whenever the engine asks what to do on its
  turn. Players can ask each other too, since the game state has their
  functions, but that doesn't count."
  [player on-turn]
  (update player :function
          (fn [decide]
            ;; Left out if missing, so the engine still refuses the player
            (when decide
              (fn [game-state player-id method params]
                (if @deciding?
                  (decide game-state player-id method params)
                  (try
                    (vreset! deciding? true)
                    (when (= :take-turn method)
                      (on-turn))
                    (decide game-state player-id method params)
                    (finally
                      (vreset! deciding? false)))))))))

(defn play-game
  "Play one game with the seats shuffled. The same seed plays the same
  game. The :seed in the result is the engine's own: it replays the game
  with the players already in :seats order.

  on-turn is called with nothing each time the engine asks a player what to
  do on its turn. That happens once a step, so the step limit is a limit on
  it too. Other decisions have no limit, nor do players asking each other, so
  only this shows that the game is getting closer to its end."
  ([players seed custom-fn] (play-game players seed custom-fn (constantly nil)))
  ([players seed custom-fn on-turn]
   (binding [rng/*rng* (rng/make seed)]
     (let [players (rng/shuffle players)]
       (compact (core/rand-game-end-state (mapv #(calling-on-turn (spec % custom-fn) on-turn) players)
                                          max-steps)
                (mapv :id players))))))
