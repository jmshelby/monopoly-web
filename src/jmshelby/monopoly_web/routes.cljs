(ns jmshelby.monopoly-web.routes
  (:require
   [bidi.bidi :as bidi]
   [clojure.string :as str]
   [pushy.core :as pushy]
   [re-frame.core :as re-frame]
   [re-frame.db :refer [app-db]]
   [jmshelby.monopoly-web.events :as events]))

;; What to show for a route. Each screen adds its own.
(defmulti panels identity)
(defmethod panels :default [_] nil)

(def ^:private routes
  ["/" [[""            :home]
        ["showdown"    :showdown]
        ["watch"       :watch]
        ["lab"         :lab]
        ;; Addresses from before the redesign
        ["setup"       :showdown]
        ["bulk-sim"    :bulk-simulation]
        ["single-game" :single-game]
        ["player-lab"  :lab]
        [true          :home]]])

(defn nav-item
  "The navigation item a route belongs to, or nil for home."
  [route]
  (case route
    (:showdown :bulk-simulation) :showdown
    (:watch :single-game)        :watch
    :lab                         :lab
    nil))

(defn- parse [url]
  (let [path (-> url
                 (str/replace #"[?#].*" "")
                 (str/replace #"(.)/+$" "$1"))]
    (bidi/match-route routes path)))

(defn url-for [route]
  (bidi/path-for routes route))

;; The old screens share one setup screen, which goes by the game mode.
(def ^:private game-modes {:showdown :bulk, :watch :single})

(defn- dispatch [{route :handler}]
  (when-let [mode (game-modes (nav-item route))]
    (re-frame/dispatch [::events/set-game-mode mode]))
  (re-frame/dispatch [::events/set-active-panel route]))

(defonce history
  (pushy/pushy dispatch parse))

(defn- current-route
  "The route for one of the names the old screens use."
  [route]
  (case route
    :battle-opoly :home
    :player-lab   :lab
    :setup        (if (= :single (get-in @app-db [:game-setup :mode])) :watch :showdown)
    route))

(defn start! []
  (pushy/start! history))

(re-frame/reg-fx
 :navigate
 (fn [route]
   (pushy/set-token! history (url-for (current-route route)))))
