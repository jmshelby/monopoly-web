(ns jmshelby.monopoly-web.views.lab
  "The Lab: write a player in Clojure, and run it against others."
  (:require
   [re-frame.core :as re-frame]
   [reagent.core :as r]
   [reagent.dom :as rdom]
   [jmshelby.monopoly-web.device :as device]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.labels :refer [counted number]]
   [jmshelby.monopoly-web.player-templates :as templates]
   [jmshelby.monopoly-web.routes :as routes]
   [jmshelby.monopoly-web.subs :as subs]
   [jmshelby.monopoly-web.views.parts :as parts]
   [jmshelby.monopoly-web.views.setup :as setup]
   ["@codemirror/commands" :refer [history historyKeymap selectAll]]
   ["@codemirror/language" :refer [bracketMatching foldGutter foldKeymap]]
   ["@codemirror/state" :refer [EditorState]]
   ["@codemirror/theme-one-dark" :refer [oneDark]]
   ["@codemirror/view" :refer [EditorView lineNumbers keymap highlightActiveLine]]
   [nextjournal.clojure-mode :as clojure-mode]))

;; ======= Editor ==============================

(defn- open-editor!
  "Puts an editor with this code in an element. Changes are saved at most once
  a second. Returns functions: :save! for changes that haven't been yet,
  :replace! for all of the code, :show! for code that may have been changed
  elsewhere, and :close!."
  [element code]
  (let [timer      (atom nil)
        view       (atom nil)
        saved      (atom code)
        save!      (fn []
                     (when @timer
                       (js/clearTimeout @timer)
                       (reset! timer nil)
                       (reset! saved (str (.. ^js @view -state -doc)))
                       (re-frame/dispatch-sync [::events/set-code @saved])))
        ;; The last that's heard from a page in the background if a phone ends it
        on-hidden  #(when (= "hidden" js/document.visibilityState) (save!))
        replace!   (fn [code]
                     (let [^js view @view]
                       (.dispatch view #js {:changes   #js {:from 0 :to (.. view -state -doc -length) :insert code}
                                            ;; Or the editor would indent it its own way
                                            :userEvent "noformat"})
                       (save!)))
        save-soon! (fn [^js update]
                     (when (and (.-docChanged update) (not @timer))
                       (reset! timer (js/setTimeout save! 1000))))
        extensions #js [oneDark
                        (history)
                        (lineNumbers)
                        (highlightActiveLine)
                        (bracketMatching)
                        (foldGutter)
                        clojure-mode/default-extensions
                        ;; Browsers can leave out the lines that aren't drawn
                        (.of keymap #js [#js {:key "Mod-a" :run selectAll}])
                        (.of keymap historyKeymap)
                        (.of keymap foldKeymap)
                        (.of (.-updateListener EditorView) save-soon!)
                        (.of (.-contentAttributes EditorView) #js {:aria-label "Player code"})]]
    (reset! view (EditorView. #js {:state  (.create EditorState #js {:doc code :extensions extensions})
                                   :parent element}))
    (js/window.addEventListener "pagehide" save!)
    (js/document.addEventListener "visibilitychange" on-hidden)
    {:save!    save!
     :replace! replace!
     :show!    #(when (not= % @saved) (replace! %))
     :close!   (fn []
                 (save!)
                 (js/window.removeEventListener "pagehide" save!)
                 (js/document.removeEventListener "visibilitychange" on-hidden)
                 (.destroy ^js @view))}))

(defn- code-editor
  "Starts with this code, and keeps its own from then on, until the code is
  changed in another tab. What open-editor! returns goes into the atom."
  [_ _]
  (r/create-class
   {:display-name "code-editor"
    :component-did-mount
    (fn [this]
      (let [[_ code editor] (r/argv this)]
        (reset! editor (open-editor! (rdom/dom-node this) code))))
    :component-did-update
    (fn [this _]
      (let [[_ code editor] (r/argv this)]
        ((:show! @editor) code)))
    :component-will-unmount
    (fn [this]
      (let [[_ _ editor] (r/argv this)]
        ((:close! @editor))))
    :reagent-render
    (fn [_ _] [:div.editor])}))

(defn- code-panel [tab code editor]
  [:div.code (assoc (parts/tab-panel "lab" :code) :class (when (= :code tab) "on"))
   [code-editor code editor]
   [:div.row
    [:p.dim.sm "Your code starts fresh every game, so it can't remember anything from one game to the next."]
    [:button.quiet {:type     "button"
                    :on-click #(when (js/confirm "Replace your code with the starter player?")
                                 ((:replace! @editor) templates/steady-player-template))}
     "Reset to the starter player"]]])

;; ======= Results =============================

(def ^:private title-id "lab-title")

(defn- errors
  "What went wrong in games, the most common first."
  [{:keys [exception-messages]}]
  [:<>
   (for [[message games] (take 3 exception-messages)]
     ^{:key message}
     [:p.warn (str "An error ended " (counted games "game") ": " message)])])

(defn- your-results [{:keys [status players results stats]}]
  (let [running?                        (= :running status)
        {:keys [headline verdict rows]} (results/your-player players results)
        bars                            (results/player-results players results)]
    [:<>
     [errors stats]
     [:div.panel.col
      [:div
       [:h3 headline (when running? " so far")]
       [:p verdict]]
      [parts/facts rows]
      [:div
       [parts/win-bars
        ;; In one place while they change
        (if running?
          (sort-by #(.indexOf players (:player %)) bars)
          bars)
        (results/even-share players results)]
       (for [text [(results/without-winner results) (results/what-the-line-means players results)]
             :when (seq text)]
         ^{:key text} [:p.dim.sm text])]]]))

(defn- results-panel [{:keys [tab status results total message line reload?] :as lab}]
  (let [running? (= :running status)]
    [:div.results.col (assoc (parts/tab-panel "lab" :results)
                             :class [(when (= :results tab) "on") (when running? "changing")])
     [:h2 {:id title-id :tab-index -1 :aria-live "polite"}
      (if running? (str "Running " (counted total "game")) "Results")]
     (when running?
       [parts/progress (count results) total])
     [parts/pace lab]
     (when running?
       [:div.row
        [parts/stop-button title-id]])
     (when message
       [:p {:class (if (= :failed status) "warn" "dim"), :role "status"}
        message (when line (str " (line " line ")"))])
     (when reload?
       [:div.row
        [parts/button {} [::events/reload-page] title-id "Reload the page"]])
     (when (= :idle status)
       [:p.dim "Run your player to see how it does."])
     (when (seq results)
       [:<>
        [your-results lab]
        [parts/report @(re-frame/subscribe [::subs/lab-report])]])]))

;; ======= Screen ==============================

(defn- opponents-panel [tab]
  [:div.opponents.col (assoc (parts/tab-panel "lab" :opponents) :class (when (= :opponents tab) "on"))
   [:h2 "Opponents"]
   [:p.dim.sm "Your player gets a random seat in every game."]
   [setup/opponent-cards]])

(defn- top-bar [{:keys [games opponents status]} editor]
  (let [amount   (events/parse-games games)
        problem  (or (when-not amount (str "Enter a number from 1 to " (number (device/max-games))))
                     (setup/which-names-to-fix "Opponent" opponents @(re-frame/subscribe [::subs/opponent-errors])))
        running? (= :running status)]
    [:div.labbar
     [:h1 "Player Lab"]
     (when problem
       [:p#lab-note.sm.warn problem])
     [:label "Games"
      [:input {:type             "number"
               :min              1
               :max              (device/max-games)
               :value            games
               :on-change        #(re-frame/dispatch [::events/set-lab-games (.. % -target -value)])
               :aria-invalid     (nil? amount)
               :aria-describedby (when problem "lab-note")}]]
     [:button.go {:type             "button"
                  :disabled         (or running? (some? problem))
                  :aria-describedby (when problem "lab-note")
                  :on-click         (fn []
                                      ((:save! @editor))
                                      (parts/change-and-focus! [::events/run-lab] title-id))}
      (if running? "Running" "Run")]]))

(defn lab []
  (r/with-let [editor (atom nil)]
    (let [{:keys [tab code] :as lab} @(re-frame/subscribe [::subs/lab])]
      [:div.lab
       [top-bar lab editor]
       [parts/tabs {:id        "lab"
                    :class     "labtabs"
                    :selected  tab
                    :on-select #(re-frame/dispatch [::events/set-lab-tab %])
                    :items     [[:code "Code"] [:opponents "Opponents"] [:results "Results"]]}]
       [:div.split
        [code-panel tab code editor]
        [:div.side {:class (when (not= :code tab) "on")}
         [opponents-panel tab]
         [results-panel lab]]]])))

(defmethod routes/panels :lab [_] [lab])
