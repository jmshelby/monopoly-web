(ns jmshelby.monopoly-web.styles
  (:require-macros
    [garden.def :refer [defcssfn]])
  (:require
    [spade.core   :refer [defglobal defclass]]
    [garden.units :refer [deg px]]
    [garden.stylesheet :refer [at-media]]
    [garden.color :refer [rgba]]))

(defcssfn linear-gradient
 ([c1 p1 c2 p2]
  [[c1 p1] [c2 p2]])
 ([dir c1 p1 c2 p2]
  [dir [c1 p1] [c2 p2]]))

(defglobal defaults
  [:body
   {:color            "#cccccc !important"
    :background-color "#0f0f23 !important"
    :font-family      "\"Courier New\", \"Monaco\", \"Consolas\", monospace !important"
    :font-weight      "normal !important"
    :font-size        "13pt !important"
    :margin           "0 !important"
    :padding          "0 !important"}]

  [:html
   {:background-color "#0f0f23 !important"}]

  [:#app
   {:background-color "#0f0f23 !important"
    :color            "#cccccc !important"
    :min-height       "100vh"}]

  [:h1 :h2 :h3 :h4 :h5 :h6
   {:color "#00cc00"
    :font-family "\"Courier New\", \"Monaco\", \"Consolas\", monospace"
    :font-weight "bold"
    :text-shadow "0 0 2px #00cc00, 0 0 5px #00cc00"}]

  [:a
   {:color "#009900"
    :text-decoration "none"
    :transition "color 0.2s ease"}
   [:&:hover
    {:color "#99ff99"}]]

  [:button
   {:background-color "#10101a"
    :border "1px solid #333340"
    :color "#cccccc"
    :font-family "\"Courier New\", \"Monaco\", \"Consolas\", monospace"
    :font-weight "normal"
    :font-size "13pt"
    :padding "0.5em 1em"
    :cursor "pointer"
    :transition "all 0.2s ease"}
   [:&:hover
    {:background-color "#1a1a2e"
     :border-color "#666666"
     :color "#ffffff"}]]

  [:.btn-primary
   {:background-color "#009900"
    :border-color     "#009900"
    :color            "#ffffff"}
   [:&:hover
    {:background-color "#00cc00"
     :border-color     "#00cc00"}]]

  [:.btn-secondary
   {:background-color "#333340"
    :border-color     "#666666"
    :color            "#cccccc"}
   [:&:hover
    {:background-color "#4a4a5a"
     :border-color     "#999999"}]]

  [:.btn-success
   {:background-color "#009900"
    :border-color     "#009900"
    :color            "#ffffff"}
   [:&:hover
    {:background-color "#00cc00"
     :border-color     "#00cc00"}]]

  [:.btn-danger
   {:background-color "#cc3333"
    :border-color     "#cc3333"
    :color            "#ffffff"}
   [:&:hover
    {:background-color "#ff3333"
     :border-color     "#ff3333"}]]

  [:.btn-info
   {:background-color "#0099cc"
    :border-color     "#0099cc"
    :color            "#ffffff"}
   [:&:hover
    {:background-color "#00ccff"
     :border-color     "#00ccff"}]]

  [:input :select
   {:background-color "transparent"
    :border "1px solid #666666"
    :color "#cccccc"
    :font-family "\"Courier New\", \"Monaco\", \"Consolas\", monospace"
    :font-weight "normal"
    :font-size "13pt"
    :padding "0.3em 0.5em"}
   [:&:focus
    {:border-color "#009900"
     :outline "none"
     :box-shadow "0 0 3px #009900"}]]

  [:.code-block
   {:background-color "#10101a"
    :border "1px solid #333340"
    :color "#cccccc"
    :font-family "\"Courier New\", \"Monaco\", \"Consolas\", monospace"
    :font-weight "normal"
    :padding "1em"
    :overflow "auto"
    :white-space "pre-wrap"}]

  [:pre :.code-block
   {:max-width  "100%"
    :overflow-x "auto"}]

  [:select
   {:max-width "100%"}]

  ;; Page layout helpers
  [:.page
   {:padding "2em"}]

  [:.button-row
   {:display   "flex"
    :flex-wrap "wrap"
    :gap       "0.5em 1em"}]

  [:.player-row
   {:display     "flex"
    :flex-wrap   "wrap"
    :align-items "center"
    :row-gap     "0.5em"}
   [:button
    {:margin-left "0.5em"}]]

  [:.player-row-label
   {:width       "6em"
    :flex-shrink "0"
    :margin      "0"}]

  [:.player-desc
   {:margin-left "6em"}]

  [:.highlight
   {:color "#ffff66"
    :background-color "transparent"}]

  ;; Player Lab Styles
  [:.player-lab-container
   {:display "flex"
    :height "100vh"}]

  [:.player-lab-left-panel
   {:width "50%"
    :border-right "1px solid #333340"
    :display "flex"
    :flex-direction "column"}]

  [:.player-lab-header
   {:padding "1em"
    :border-bottom "1px solid #333340"
    :background-color "#0f0f23"}
   [:h3
    {:margin "0 0 1em 0"}]]

  [:.player-lab-buttons
   {:display "flex"
    :flex-wrap "wrap"
    :gap "1em"}]

  [:.player-lab-editor-area
   {:flex "1"
    :padding "1em"}
   [:h4
    {:margin-bottom "0.5em"}]]

  ;; CodeMirror 6 container styling (oneDark theme handles most styling)
  [:.cm-editor
   {:height "800px !important"
    :font-family "\"Courier New\", \"Monaco\", \"Consolas\", monospace !important"
    :font-size "14px !important"
    :border "1px solid #333340 !important"}]

  [:.cm-focused
   {:outline "none !important"
    :border-color "#009900 !important"
    :box-shadow "0 0 3px #009900 !important"}]

  [:.player-lab-right-panel
   {:width "50%"
    :padding "2em"
    :background-color "#0f0f23"}]

  [:.player-lab-placeholder
   {:border "2px dashed #333340"
    :padding "2em"
    :text-align "center"
    :margin-top "2em"
    :color "#666666"
    :background-color "#10101a"}
   [:p
    {:margin "0.5em 0"}]]

  ;; Narrow screens (phones)
  (at-media {:max-width "700px"}
    ["*" "*::before" "*::after"
     {:box-sizing "border-box"}]
    [:body
     {:font-size "11pt !important"}]
    [:h1
     {:font-size "1.6em"}]
    [:button
     {:white-space "normal"
      :max-width   "100%"}]
    [:.page
     {:padding "1em"}]
    [:.player-row-label
     {:width        "auto"
      :margin-right "0.5em"}]
    [:.player-row
     [:select
      {:flex      "1 1 0"
       :min-width "0"}]]
    [:.player-desc
     {:margin-left "0"}]
    [:.player-lab-container
     {:flex-direction "column"
      :height         "auto"}]
    [:.player-lab-left-panel :.player-lab-right-panel
     {:width        "100%"
      :border-right "none"}]
    [:.player-lab-right-panel
     {:padding "1em"}]
    [:.cm-editor
     {:height "60vh !important"}]))

(defclass level1
  []
  {:color :green})
