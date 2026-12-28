(ns jmshelby.monopoly-web.worker
  "Plays games in a background worker. The page sends one game at a time, and
  gets its result."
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
  "Plays a game, passing each message for the page to post!. Lab code is
  compiled again for every game, so it can't remember anything from one game
  to the next."
  [{:keys [kind players seed code]} post!]
  (let [{:keys [decide error]} (when code (player-eval/compile-player code))
        post-progress!         (at-most-every progress-ms #(post! {:type :progress}))]
    (post! (if error
             (assoc error :type :error)
             {:type  :result
              :value (case kind
                       :game  (play/play-game players seed decide post-progress!)
                       :watch (recording/record players seed post-progress!))}))))

(defn init []
  (let [post-message (.bind js/self.postMessage js/self)
        post!        #(post-message (pr-str %))]
    ;; Taken away from Lab code, whose messages would look like the worker's
    (set! js/self.postMessage nil)
    (js/self.addEventListener "message" #(run-job! (edn/read-string (.-data %)) post!))
    (post! {:type :ready :version version/id})))
