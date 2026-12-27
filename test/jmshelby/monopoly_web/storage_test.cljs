(ns jmshelby.monopoly-web.storage-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [jmshelby.monopoly-web.storage :as storage]))

(defn- with-local-storage
  "Run f while reading js/localStorage calls getter."
  [getter f]
  (let [before (js/Object.getOwnPropertyDescriptor js/globalThis "localStorage")]
    (js/Object.defineProperty js/globalThis "localStorage" #js {:configurable true :get getter})
    (try
      (f)
      (finally
        (if before
          (js/Object.defineProperty js/globalThis "localStorage" before)
          (js-delete js/globalThis "localStorage"))))))

(defn- fake-storage [items]
  #js {:getItem (fn [k] (get @items k nil))
       :setItem (fn [k v] (swap! items assoc k v))})

(deftest data-survives-a-round-trip
  (let [fake (fake-storage (atom {}))
        data [{:id "a" :name "*Leo* \"é\"" :strategy :shark :settings {:reserve 1.5}}]]
    (with-local-storage (constantly fake)
      (fn []
        (is (nil? (storage/read-edn "table")))
        (storage/write-edn! "table" data)
        (is (= data (storage/read-edn "table")))))))

(deftest unreadable-data-is-nil
  (doseq [text ["" "{:a" "#unknown/tag 1" "}"]]
    (with-local-storage (constantly (fake-storage (atom {"table" text})))
      #(is (nil? (storage/read-edn "table"))))))

(deftest never-throws
  (doseq [[what getter]
          {"storage is missing"  (constantly js/undefined)
           "reading it throws"   #(throw (js/Error. "SecurityError"))
           "storage is full"     (constantly #js {:getItem #(throw (js/Error. "no"))
                                                  :setItem #(throw (js/Error. "QuotaExceededError"))})}]
    (testing what
      (with-local-storage getter
        (fn []
          (is (nil? (storage/read-edn "table")))
          (is (nil? (storage/write-edn! "table" [1]))))))))
