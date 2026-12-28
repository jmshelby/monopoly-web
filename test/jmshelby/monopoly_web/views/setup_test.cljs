(ns jmshelby.monopoly-web.views.setup-test
  (:require
   [cljs.test :refer [deftest is testing use-fixtures]]
   [clojure.string :as str]
   [re-frame.core :as re-frame]
   [jmshelby.monopoly-web.events :as events]
   [jmshelby.monopoly-web.strategies :as strategies]
   [jmshelby.monopoly-web.strategies-test :refer [switchable tunable]]
   [jmshelby.monopoly-web.test-helpers :refer [all render stubbed-effects]]
   [jmshelby.monopoly-web.views.setup :as setup]))

(def ^:private players
  [{:id "a" :name "Leo" :color 1 :strategy :shark :settings {}}
   {:id "b" :name "<b>Maya</b>" :color 0 :strategy :steady :settings {}}
   {:id "c" :name "Nina" :color 5 :strategy :shark :settings {}}])

(def ^:private dispatch re-frame/dispatch-sync)

(use-fixtures :each
  stubbed-effects
  {:before #(dispatch [::events/initialize-db players])})

(defn- cards [& [options]]
  (render [setup/player-cards options]))

(deftest a-card-for-each-player
  (let [html (cards)]
    (is (= ["Leo" "&lt;b&gt;Maya&lt;/b&gt;" "Nina"] (all #"<input[^>]* value=\"(.*?)\"" html)))
    (is (= ["1" "0" "5"] (all #"background:var\(--p(\d)\)" html)))
    (is (= ["Shark" "Steady" "Shark"] (all #"<option selected=\"\"[^>]*>(.*?)</option>" html)))
    (is (= (map :label (strategies/entries))
           (take (count (strategies/entries)) (all #"<option[^>]*>(.*?)</option>" html))))
    (testing "with what its strategy is like"
      (is (str/includes? html (str "Hard to beat. " (:description (strategies/entry :shark))))))))

(deftest between-two-and-six-players
  (is (= 3 (count (re-seq #"aria-label=\"Remove " (cards)))))
  (dispatch [::events/table-remove-player "a"])
  (is (not (str/includes? (cards) "Remove ")))
  (dotimes [_ 4]
    (is (not (re-find #"aria-disabled=\"true\"[^>]*>Add a player" (cards))))
    (dispatch [::events/table-add-player]))
  (testing "the button stays, so an extra click doesn't hit the one after it"
    (is (re-find #"aria-disabled=\"true\"[^>]*>Add a player</button><button[^>]*>Shuffle strategies" (cards)))
    (is (not (re-find #"<button[^>]* disabled" (cards)))))
  (is (= 6 (count (re-seq #"aria-label=\"Remove " (cards))))))

(deftest a-name-that-cant-be-used-stays-in-its-box
  (is (not (re-find #"aria-invalid=\"true\"|taken" (cards))))
  (dispatch [::events/type-name "c" "leo "])
  (let [html (cards)]
    (is (= ["Leo" "&lt;b&gt;Maya&lt;/b&gt;" "leo "] (all #"<input[^>]* value=\"(.*?)\"" html)))
    (is (= 1 (count (re-seq #"That name is taken" html))))
    (testing "and the box says what's wrong with it"
      (let [[_ described-by] (re-find #"<input[^>]*aria-describedby=\"(.*?)\"" html)]
        (is (str/includes? html "aria-invalid=\"true\""))
        (is (re-find (re-pattern (str "id=\"" described-by "\"[^>]*>That name is taken")) html))))))

(deftest leaving-a-box-or-pressing-enter-uses-the-name
  (let [seen  (atom [])
        box   ((setup/text-box {}) {:value "Leo" :on-type #(swap! seen conj %) :on-leave #(swap! seen conj :left)})
        props (second box)
        key   (fn [key composing?] #js {:key key :nativeEvent #js {:isComposing composing?}})]
    ((:on-change props) #js {:target #js {:value "Bo"}})
    ((:on-key-down props) (key "o" false))
    ;; Enter also chooses a word while someone types Japanese, for example
    ((:on-key-down props) (key "Enter" true))
    (is (= ["Bo"] @seen))
    ((:on-key-down props) (key "Enter" false))
    ((:on-blur props) #js {})
    (is (= ["Bo" :left :left] @seen))))

(deftest playing-order-only-where-it-matters
  (let [html (cards {:ordered? true})]
    (is (= ["Goes first" "Second" "Third"] (all #"class=\"pos\">(.*?)<" html)))
    (testing "the ends can't move further"
      (is (= ["Move Leo earlier" "Move Nina later"]
             (all #"<button[^>]*disabled=\"\"[^>]*aria-label=\"(Move .*?)\"" html)))
      (is (= 6 (count (re-seq #"aria-label=\"Move " html))))))
  (is (not (re-find #"Goes first|Second|Move " (cards)))))

;; ======= Settings ============================

(defn- tune [id strategy]
  (dispatch [::events/table-set-strategy id strategy]))

(deftest a-strategys-settings-get-controls
  (is (not (str/includes? (cards) "class=\"setting")))
  (binding [strategies/*site-entries* [tunable switchable]]
    (tune "a" :tunable)
    (tune "b" :switchable)
    (dispatch [::events/table-set-setting "a" :style :wild])
    (let [html (cards)]
      (is (re-find #"Cash to keep</span><input" html))
      (let [number (re-find #"<input[^>]*type=\"number\"[^>]*>" html)]
        (is (every? #(str/includes? number %) ["min=\"0\"" "max=\"1000\"" "step=\"50\"" "value=\"200\""])
            number))
      (is (re-find #"Style.*?<option value=\"0\">Calm</option><option selected=\"\" value=\"1\">Wild</option>" html))
      (is (re-find #"<button[^>]*role=\"switch\"[^>]*aria-checked=\"true\"[^>]*>Makes trades" html))
      (testing "and none for a strategy without them"
        (is (= 3 (count (re-seq #"class=\"setting|role=\"switch\"" html))))))))

(deftest controls-change-the-setting
  (let [sent    (atom [])
        player  {:id "a" :settings {:reserve 200 :style :calm :trades true}}
        [reserve style] (:settings tunable)
        [trades] (:settings switchable)
        typing  (fn [text] #js {:target #js {:value text}})
        props   (fn [setting] (some #(when (map? %) %) (last (setup/setting-control player setting))))]
    (with-redefs [re-frame/dispatch #(swap! sent conj (drop 1 %))]
      (testing "a number, once there is one"
        (doseq [text ["" "-" "40"]]
          ((:on-type (props reserve)) text))
        (is (= [["a" :reserve 40]] @sent)))
      (reset! sent [])
      ((:on-change (props style)) (typing "1"))
      ((:on-click (second (setup/setting-control player trades))))
      (is (= [["a" :style :wild] ["a" :trades false]] @sent)))))
