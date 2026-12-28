(ns jmshelby.monopoly-web.views.shell
  "What's around every screen: the site's name and the navigation."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [reagent.dom :as rdom]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.subs :as subs]))

(defn- nav [current]
  [:nav {:aria-label "Main"}
   (for [[item label] [[:showdown "Showdown"] [:watch "Watch"] [:lab "Lab"]]]
     ^{:key item}
     [:a {:href         (routes/url-for item)
          :aria-current (when (= item current) "page")}
      label])])

(defn- start-at-top!
  "Shows a new screen from its top, and has the keyboard and screen readers
  carry on from there too."
  [main]
  (js/window.scrollTo 0 0)
  (set! (.-scrollTop main) 0)
  (.focus main #js {:preventScroll true}))

(defn- screen [_]
  (r/create-class
   {:display-name "screen"
    :component-did-update
    (fn [this [_ previous]]
      ;; Not for the first screen, which has only just been opened
      (when (and previous (not= previous (second (r/argv this))))
        (start-at-top! (rdom/dom-node this))))
    :reagent-render
    (fn [route]
      [:main {:tab-index -1}
       ^{:key (str route)} [:<> (routes/panels route)]])}))

(defn shell []
  (let [route @(re-frame/subscribe [::subs/active-panel])]
    [:<>
     [:header [:a {:href (routes/url-for :home)} "Monopolyistics"]]
     [nav (routes/nav-item route)]
     [screen route]]))
