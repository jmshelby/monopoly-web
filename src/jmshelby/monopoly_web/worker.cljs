(ns jmshelby.monopoly-web.worker
  "Plays games in a background worker. The page sends it one job, and it
  answers with each result as soon as it has it."
  (:require
   [clojure.edn :as edn]
   [jmshelby.monopoly-web.game.play :as play]
   [jmshelby.monopoly-web.game.recording :as recording]
   [jmshelby.monopoly-web.player-eval :as player-eval]
   [jmshelby.monopoly-web.version :as version]))

(def ^:private progress-ms 250)

(defn- at-most-every
  "f, but calls that come less than ms after one that got through do nothing."
  [ms f]
  (let [last-call (volatile! ##-Inf)]
    (fn []
      (let [now (js/performance.now)]
        (when (<= ms (- now @last-call))
          (vreset! last-call now)
          (f))))))

(defn run-job!
  "Plays a job's games, passing each message for the page to post!."
  [{:keys [kind players seeds seed code]} post!]
  (let [{:keys [decide error]} (when code (player-eval/compile-player code))
        post-result!           (fn [value] (post! {:type :result :value value}))]
    (if error
      (post! (assoc error :type :error))
      (do
        (case kind
          :games (doseq [seed seeds]
                   (post-result! (play/play-game players seed decide)))
          :watch (post-result! (recording/record players seed
                                                 (at-most-every progress-ms #(post! {:type :progress})))))
        (post! {:type :finished})))))

(defn- post-to-page! [message]
  (js/self.postMessage (pr-str message)))

(defn init []
  (js/self.addEventListener "message" #(run-job! (edn/read-string (.-data %)) post-to-page!))
  (post-to-page! {:type :ready :version version/id}))
