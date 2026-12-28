(ns jmshelby.monopoly-web.views.shell
  "What's around every screen: the site's name and the navigation."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [reagent.dom :as rdom]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.scrolling :as scrolling]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.views.parts :as parts]))

(def ^:private items
  [[:showdown "Showdown"] [:watch "Watch"] [:lab "Lab"]])

(defn- title [route]
  (if-let [label ((into {} items) (routes/nav-item route))]
    (str label " · Monopolyistics")
    "Monopolyistics"))

(defn- to-top
  "What pressing a link to the address that's already open does. Nothing with a
  key held down, as that opens the link somewhere else."
  [event]
  (when (and (= js/location.href (.. event -currentTarget -href))
             (not (or (.-altKey event) (.-ctrlKey event) (.-metaKey event) (.-shiftKey event))))
    (scrolling/go-to! 0)))

(defn- link [target attributes label]
  [:a (merge {:href (routes/url-for target) :on-click to-top} attributes)
   label])

(defn- nav [route]
  [:nav {:aria-label "Main"}
   (for [[item label] items]
     ^{:key item}
     [link item {:aria-current (when (= item (routes/nav-item route)) "page")}
      [:<> label [parts/running-mark item]]])])

(defn- screen [_ _]
  (r/create-class
   {:display-name "screen"
    :component-did-mount
    (fn [_] (scrolling/start!))
    :get-snapshot-before-update
    (fn [_ _] (scrolling/position))
    :component-did-update
    (fn [this [_ _ previous] _ position]
      (let [[_ route stop] (r/argv this)]
        (when (not= previous stop)
          (set! js/document.title (title route))
          ;; Not for the first screen, which has only just been opened
          (when previous
            (scrolling/leave! position)
            ;; The keyboard and screen readers carry on from the new screen
            (.focus (rdom/dom-node this) #js {:preventScroll true}))
          (scrolling/open! stop))))
    :reagent-render
    (fn [route _]
      [:main {:tab-index -1}
       ^{:key (str route)} [:<> (routes/panels route)]])}))

(defn shell []
  (let [route @(re-frame/subscribe [::subs/active-panel])
        stop  @(re-frame/subscribe [::subs/stop])]
    [:<>
     [:header [link :home nil "Monopolyistics"]]
     [nav route]
     [screen route stop]]))
