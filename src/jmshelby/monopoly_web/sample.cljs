(ns jmshelby.monopoly-web.sample
  "Real results kept for the home page, so nothing has to run to show them.")

(def ^:private players
  [{:id "maya" :name "Maya" :color 0 :strategy :shark :settings {}}
   {:id "leo" :name "Leo" :color 1 :strategy :shark :settings {}}
   {:id "nina" :name "Nina" :color 2 :strategy :steady :settings {}}
   {:id "omar" :name "Omar" :color 3 :strategy :impulsive :settings {}}])

(def ^:private wins
  {"leo" 200, "maya" 182, "nina" 89, "omar" 27, nil 2})

(def showdown
  "A run of 500 games, with only the winner of each."
  {:players players
   :results (vec (mapcat (fn [[id games]] (repeat games {:winner id})) wins))})

(def watched
  "One turn of a game recorded with seed 138."
  {:players players
   :turn    122
   :turns   206
   :frame   {:tx     517
             :cells  [10 23 2 19]
             :cash   [404 346 238 20]
             :worth  [699 986 1998 270]
             :out    #{}
             :owners {:mediterranean-ave     {:player 0 :houses 0}
                      :baltic-ave            {:player 0 :houses 1}
                      :reading-railroad      {:player 3 :houses 0}
                      :oriental-ave          {:player 2 :houses 5}
                      :vermont-ave           {:player 2 :houses 5}
                      :connecticut-ave       {:player 2 :houses 5}
                      :st-charles-place      {:player 0 :houses 1}
                      :electric-company      {:player 3 :houses 0}
                      :states-ave            {:player 0 :houses 1}
                      :virginia-ave          {:player 0 :houses 0}
                      :pennsylvania-railroad {:player 1 :houses 0}
                      :st-james-place        {:player 3 :houses 0}
                      :tennessee-ave         {:player 3 :houses 0}
                      :new-york-ave          {:player 3 :houses 0}
                      :kentucky-ave          {:player 1 :houses 2}
                      :indiana-ave           {:player 1 :houses 1}
                      :illinois-ave          {:player 1 :houses 1}
                      :b&o-railroad          {:player 3 :houses 0}
                      :atlantic-ave          {:player 2 :houses 2}
                      :ventnor-ave           {:player 2 :houses 2}
                      :water-works           {:player 3 :houses 0}
                      :marvin-gardens        {:player 2 :houses 2}
                      :pacific-ave           {:player 3 :houses 0}
                      :north-carolina-ave    {:player 3 :houses 0}
                      :pennsylvania-ave      {:player 3 :houses 0}
                      :park-place            {:player 2 :houses 0}
                      :boardwalk             {:player 2 :houses 0}}}})
