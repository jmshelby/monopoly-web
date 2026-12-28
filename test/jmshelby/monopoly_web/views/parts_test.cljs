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
  (is (str/includes? (render-to-static-markup [parts/seat-dot 3]) "background:var(--p3)")))

(deftest expandable-sections
  (is (= "<details><summary>Auctions</summary><p>None</p></details>"
         (render-to-static-markup [parts/section "Auctions" [:p "None"]]))))

;; ======= Tabs ================================

(def ^:private tab-items [[:log "Log"] [:numbers "Numbers"] [:moments "Moments"]])

(deftest tabs-say-which-is-selected
  (let [html (render-to-static-markup [parts/tabs {:selected :numbers :on-select identity :items tab-items}])]
    (is (str/includes? html "role=\"tablist\""))
    (is (= ["Log" "Numbers" "Moments"] (all #"role=\"tab\"[^>]*>(.*?)</button>" html)))
    (is (= ["false" "true" "false"] (all #"aria-selected=\"(\w+)\"" html)))
    (testing "only the selected one is a stop for the Tab key"
      (is (= ["-1" "0" "-1"] (all #"tabindex=\"(-?\d)\"" (str/lower-case html)))))))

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
