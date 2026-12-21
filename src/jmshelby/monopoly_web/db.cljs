(ns jmshelby.monopoly-web.db)

(def default-db
  {:active-panel :battle-opoly
   :route-params {}

   ;; Game setup configuration
   :game-setup {:mode nil
                ;; One entry per seat, profile ids from players.registry
                :players [{:profile :steady} {:profile :steady}
                          {:profile :steady} {:profile :steady}]}

   ;; Single game state and results
   :single-game {:state nil
                 :running? false
                 :summary nil
                 :log []}

   ;; Bulk simulation state and results
   :bulk-simulation {:running? false
                     :progress 0
                     :total-games 0
                     :results nil
                     :config {}}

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
