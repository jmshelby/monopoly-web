(ns jmshelby.monopoly-web.views.parts-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.string :as str]
   [reagent.dom.server :refer [render-to-static-markup]]
   [jmshelby.monopoly-web.game.results :as results]
   [jmshelby.monopoly-web.views.parts :as parts]))

(def ^:private players
  [{:id "a" :name "Leo" :color 1 :strategy :shark}
   {:id "b" :name "<b>Maya</b>" :color 0 :strategy :custom}
   {:id "c" :name "Nina" :color 5 :strategy :steady}])

(defn- all [pattern text]
  (map second (re-seq pattern text)))

(deftest a-bar-for-each-player
  (let [rows (results/player-results players [{:winner "a"} {:winner "a"} {:winner "b"} {:winner nil}])
        html (render-to-static-markup [parts/win-bars rows (/ 100 3)])]
    (testing "most wins first, with the name as typed and the strategy"
      (is (= ["Leo" "&lt;b&gt;Maya&lt;/b&gt;" "Nina"] (all #"<span>(.*?)<small>" html)))
      (is (= ["Shark" "Your player" "Steady"] (all #"<small>(.*?)</small>" html))))
    (is (= ["50%" "25%" "0%"] (all #"<b>(.*?)</b>" html)))
    (testing "in the player's own color"
      (is (= [["50" "1"] ["25" "0"] ["0" "5"]]
             (map rest (re-seq #"width:(\d+)%;background:var\(--p(\d)\)" html)))))
    (testing "against an even share"
      (is (= 3 (count (re-seq #"left:33\.33\d+%" html)))))))

(deftest tiny-and-huge-shares-arent-rounded-away
  (let [html (render-to-static-markup
              [parts/win-bars [{:player (first players) :wins 747 :rate 99.6}
                               {:player (second players) :wins 3 :rate 0.4}]
               50])]
    (is (= ["&gt;99%" "&lt;1%"] (all #"<b>(.*?)</b>" html)))))

(deftest seat-dots
  (is (str/includes? (render-to-static-markup [parts/seat-dot 3]) "background:var(--p3)"))
  (testing "that can be seen without a color too"
    (is (str/includes? (render-to-static-markup [parts/seat-dot nil]) "background:var(--dim)"))))

;; ======= Player colors =======================

(def ^:private colors
  "The site's named colors, as [red green blue] from 0 to 1, without gamma."
  (into {}
        (for [[_ name hex] (re-seq #"--(\w+): #(\w{6});"
                                   (.readFileSync (js/require "fs") "resources/public/css/site.css" "utf8"))]
          [name (for [part (re-seq #".." hex)
                      :let [c (/ (js/parseInt part 16) 255)]]
                  (if (<= c 0.04045) (/ c 12.92) (js/Math.pow (/ (+ c 0.055) 1.055) 2.4)))])))

(defn- times [matrix v]
  (map #(reduce + (map * % v)) matrix))

;; How the three kinds of color blindness change a color, at their strongest (Machado, 2009)
(def ^:private sights
  {"full color sight" [[1 0 0] [0 1 0] [0 0 1]]
   "red blindness"    [[0.152286 1.052583 -0.204868] [0.114503 0.786281 0.099216] [-0.003882 -0.048116 1.051998]]
   "green blindness"  [[0.367322 0.860646 -0.227968] [0.280085 0.672501 0.047413] [-0.011820 0.042940 0.968881]]
   "blue blindness"   [[1.255528 -0.076749 -0.178779] [-0.078411 0.930809 0.147602] [0.004733 0.691367 0.303900]]})

(defn- lab
  "A color as [lightness, green to red, blue to yellow], where distances match what people see."
  [color]
  (let [[x y z] (map (fn [v white]
                       (let [t (/ v white)]
                         (if (< 0.008856 t) (js/Math.cbrt t) (+ (* 7.787 t) (/ 16 116)))))
                     (times [[0.4125 0.3576 0.1804] [0.2127 0.7152 0.0722] [0.0193 0.1192 0.9503]] color)
                     [0.95047 1 1.08883])]
    [(- (* 116 y) 16) (* 500 (- x y)) (* 200 (- y z))]))

(deftest players-can-be-told-apart
  (doseq [[sight matrix] sights
          :let [seen (fn [name] (lab (map #(max 0 (min 1 %)) (times matrix (colors name)))))]
          a (range 6)
          b (range a)]
    (is (< 12 (apply js/Math.hypot (map - (seen (str "p" a)) (seen (str "p" b)))))
        (str "players " a " and " b " with " sight))))

(deftest player-colors-can-be-seen
  (let [luminance #(reduce + (map * [0.2126 0.7152 0.0722] (colors %)))]
    (doseq [player     ["p0" "p1" "p2" "p3" "p4" "p5" "dim"]
            background ["panel" "panel2"]]
      (is (< 3 (/ (+ 0.05 (luminance player)) (+ 0.05 (luminance background)))) (str player " on " background)))))

(deftest expandable-sections
  (is (= "<details><summary>Auctions</summary><p>None</p></details>"
         (render-to-static-markup [parts/section "Auctions" [:p "None"]]))))

(deftest rows-of-facts
  (is (= "<dl><div><dt>Sold</dt><dd>12</dd></div><div><dt>Sold</dt><dd>3</dd></div></dl>"
         (render-to-static-markup [parts/facts [["Sold" "12"] ["Sold" "3"]]]))))

;; ======= Tabs ================================

(def ^:private tab-items [[:log "Log"] [:numbers "Numbers"] [:moments "Moments"]])

(deftest tabs-say-which-is-selected
  (let [html (render-to-static-markup [parts/tabs {:selected :numbers :on-select identity :items tab-items}])]
    (is (str/includes? html "role=\"tablist\""))
    (is (= ["Log" "Numbers" "Moments"] (all #"role=\"tab\"[^>]*>(.*?)</button>" html)))
    (is (= ["false" "true" "false"] (all #"aria-selected=\"(\w+)\"" html)))
    (testing "only the selected one is a stop for the Tab key"
      (is (= ["-1" "0" "-1"] (all #"tabindex=\"(-?\d)\"" (str/lower-case html)))))))

(deftest tabs-belong-to-their-panel
  (let [html      (render-to-static-markup
                   [:div
                    [parts/tabs {:selected :numbers :on-select identity :items tab-items :id "watch" :class "labtabs"}]
                    [:div (parts/tab-panel "watch" :numbers) "42"]])
        attribute (fn [name] (all (re-pattern (str " " name "=\"([^\"]*)\"")) html))]
    (is (str/includes? html "class=\"tabs labtabs\""))
    (testing "only the selected tab's panel is sure to be there"
      (is (= ["watch-numbers"] (attribute "aria-controls"))))
    (is (= ["watch-log-tab" "watch-numbers-tab" "watch-moments-tab" "watch-numbers"] (attribute "id")))
    (is (= ["watch-numbers-tab"] (attribute "aria-labelledby")))
    (is (= ["tablist" "tab" "tab" "tab" "tabpanel"] (attribute "role")))))

(defn- press
  "What pressing a key does: the tab it selects, the tab it focuses, and
  whether the page is kept from scrolling."
  [selected key & [held]]
  (let [done    (atom {})
        [_ {:keys [on-key-down]}] (parts/tabs {:selected  selected
                                               :on-select #(swap! done assoc :selected %)
                                               :items     tab-items})
        buttons (to-array (for [[k] tab-items]
                            #js {:focus #(swap! done assoc :focused k)}))]
    (on-key-down (doto #js {:key            key
                            :currentTarget  #js {:children buttons}
                            :preventDefault #(swap! done assoc :handled? true)}
                   (cond-> held (aset held true))))
    @done))

(deftest arrow-keys-move-between-tabs
  (doseq [[from key to] [[:log "ArrowRight" :numbers]
                         [:numbers "ArrowLeft" :log]
                         [:moments "ArrowRight" :log]
                         [:log "ArrowLeft" :moments]
                         [:numbers "Home" :log]
                         [:numbers "End" :moments]]]
    (is (= {:selected to :focused to :handled? true} (press from key)) (str key " from " from)))
  (is (= {} (press :log "Tab") (press :log "a")))
  (testing "but not the ones that go back a page"
    (is (= {} (press :numbers "ArrowLeft" "altKey") (press :numbers "ArrowLeft" "metaKey")))))
