(ns jmshelby.monopoly-web.storage
  "Data kept in the browser between visits. Storage can be missing,
  blocked or full, and what it holds can be damaged, so neither
  function ever throws."
  (:require
   [clojure.edn :as edn]))

(defn read-edn
  "The data saved under this key, or nil if there's none to read."
  [key]
  (try
    (some-> (.getItem js/localStorage key) edn/read-string)
    (catch :default _ nil)))

(defn write-edn!
  "Save data under this key, if the browser allows it."
  [key data]
  (try
    (.setItem js/localStorage key (pr-str data))
    (catch :default _))
  nil)
