(ns jmshelby.monopoly-web.core
  (:require
   [reagent.dom :as rdom]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.effects]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.storage :as storage]
   [jmshelby.monopoly-web.views.home]
   [jmshelby.monopoly-web.views.lab]
   [jmshelby.monopoly-web.views.shell :refer [shell]]
   [jmshelby.monopoly-web.views.showdown]
   [jmshelby.monopoly-web.views.watch]))

(defn ^:dev/after-load mount-root []
  (re-frame/clear-subscription-cache!)
  (let [root-el (.getElementById js/document "app")]
    (rdom/unmount-component-at-node root-el)
    (rdom/render [shell] root-el)))

(defn init []
  (routes/start!)
  (re-frame/dispatch-sync [::events/initialize-db
                           (storage/read-edn events/table-key)
                           (storage/read-edn events/code-key)])
  (mount-root))
