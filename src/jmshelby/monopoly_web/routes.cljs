(ns jmshelby.monopoly-web.routes
  (:require
   [bidi.bidi :as bidi]
   [clojure.string :as str]
   [pushy.core :as pushy]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.scrolling :as scrolling]))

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
        ["bulk-sim"    :showdown]
        ["single-game" :single-game]
        ["player-lab"  :lab]
        [true          :home]]])

(defn nav-item
  "The navigation item a route belongs to, or nil for home."
  [route]
  (case route
    (:watch :single-game) :watch
    (:showdown :lab)      route
    nil))

(defn- parse [url]
  (let [path (-> url
                 (str/replace #"[?#].*" "")
                 (str/replace #"(.)/+$" "$1"))]
    (bidi/match-route routes path)))

(defn url-for [route]
  (bidi/path-for routes route))

(defn- dispatch [{route :handler}]
  ;; By the time the screen is drawn, the browser can be at another stop
  (re-frame/dispatch [::events/set-active-panel route (scrolling/stop)]))

;; Waits until it's needed, because it can only be made in a browser
(defonce ^:private history
  (delay (pushy/pushy dispatch parse)))

(defn start! []
  (pushy/start! @history))

(defn- current-route
  "The route for one of the names the old screens use."
  [route]
  (case route
    :battle-opoly :home
    :player-lab   :lab
    :setup        :watch
    route))

(defn go!
  "Moves to the screen for a route."
  [route]
  (pushy/set-token! @history (url-for (current-route route))))
