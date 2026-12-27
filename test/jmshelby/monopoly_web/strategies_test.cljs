(ns jmshelby.monopoly-web.strategies-test
  (:require
   [cljs.test :refer [deftest is]]
   [jmshelby.monopoly.players.registry :as registry]
   [jmshelby.monopoly-web.strategies :as s]))

(def tunable
  {:id :tunable :label "Tunable" :description "Test only." :difficulty :easy
   :settings [{:key :reserve :label "Cash to keep" :kind :number :default 200 :min 0 :max 1000 :step 50}
              {:key :style :label "Style" :kind :choice :default :calm :options [[:calm "Calm"] [:wild "Wild"]]}]
   :make-decide (fn [settings] (fn [& _] settings))})

(def switchable
  {:id :switchable :label "Switchable" :description "Test only." :difficulty :easy
   :settings [{:key :trades :label "Makes trades" :kind :toggle :default true}]
   :make-decide (fn [settings] (fn [& _] settings))})

(deftest built-in-strategies-come-from-the-engine
  (is (= (map :id registry/profiles) (map :id (s/entries))))
  (is (every? #(and (:label %) (:description %) (:difficulty %)) (s/entries))))

(deftest site-strategies-need-only-an-entry
  (binding [s/*site-entries* [tunable]]
    (is (= :tunable (:id (last (s/entries)))))
    (is (= {:reserve 200 :style :calm} (s/default-settings :tunable)))
    (is (= {:reserve 1000 :style :calm} (s/clean-settings :tunable {:reserve 9999 :style :nope :junk 1})))
    (is (= {:reserve 400 :style :calm} ((s/decide-fn :tunable {:reserve 400}))))))

(deftest usable-settings-are-kept
  (binding [s/*site-entries* [tunable switchable]]
    (is (= {:reserve 0 :style :wild} (s/clean-settings :tunable {:reserve 0 :style :wild})))
    (is (= {:reserve 0 :style :calm} (s/clean-settings :tunable {:reserve -5})))
    (is (= {:trades false} (s/clean-settings :switchable {:trades false})))))

(deftest settings-of-the-wrong-type-fall-back-to-defaults
  (binding [s/*site-entries* [tunable switchable]]
    (doseq [reserve ["400" nil js/NaN :lots [400] true]]
      (is (= {:reserve 200 :style :wild}
             (s/clean-settings :tunable {:reserve reserve :style :wild}))))
    (doseq [style ["wild" nil 1 [:wild]]]
      (is (= {:reserve 400 :style :calm}
             (s/clean-settings :tunable {:reserve 400 :style style}))))
    (doseq [trades ["false" nil 0]]
      (is (= {:trades true} (s/clean-settings :switchable {:trades trades}))))
    (doseq [settings [nil 7 "x" [] [1 2] #{:reserve}]]
      (is (= {:reserve 200 :style :calm} (s/clean-settings :tunable settings))))))

(deftest strategies-without-settings
  (is (= {} (s/default-settings :shark)))
  (is (= {} (s/clean-settings :shark {:junk 1})))
  (is (= (registry/decide-fn :shark) (s/decide-fn :shark {}) (s/decide-fn :shark nil))))

(deftest default-strategy-exists
  (is (= s/default-id (:id (s/entry s/default-id)))))

(deftest unknown-strategies
  (is (nil? (s/entry :retired)))
  (is (= {} (s/default-settings :retired) (s/clean-settings :retired {:junk 1})))
  (is (thrown-with-msg? js/Error #"Unknown strategy" (s/decide-fn :retired {}))))
