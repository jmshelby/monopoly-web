(ns jmshelby.monopoly-web.db)

(def default-db
  {:active-panel nil
   ;; Which stop in the browser's history that's for
   :stop nil

   ;; The players that Showdown and Watch share, in playing order
   :table []
   ;; Names in their boxes that can't be used yet, by player id
   :name-drafts {}

   ;; The run in progress, or nil. :owner is the key its state is under
   :run nil ; {:id :owner}

   :showdown {:games      100
              :status     :idle ; or :running, :done, :stopped, :failed
              ;; The rest is about the latest run. :players are the ones it started with
              :players    []
              :results    []
              :stats      nil
              :total      0
              :message    nil
              :started-at nil}

   ;; ======= For the old screens ==============

   :game-setup {;; One entry per seat, profile ids from players.registry
                :players [{:profile :steady} {:profile :steady}
                          {:profile :steady} {:profile :steady}]}

   ;; Single game state and results
   :single-game {:state nil
                 :running? false
                 :summary nil
                 :log []}

   ;; Player lab state
   :player-lab {:num-games 300
                ;; Profiles for the three seats facing the custom player
                :opponents [:steady :steady :steady]
                :code nil
                :running? false
                :progress 0
                :total-games 0
                :results []
                :stats nil}

   ;; UI state
   :loading? false
   :error-message nil})
