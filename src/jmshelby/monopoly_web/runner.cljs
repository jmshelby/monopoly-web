(ns jmshelby.monopoly-web.runner
  "Runs games in the background, so the page stays smooth. The engine's
  caches grow with every game, and only ending a worker frees that memory,
  so a long run goes through several workers, one after another."
  (:require
   [clojure.edn :as edn]
   [jmshelby.monopoly-web.config :as config]
   [jmshelby.monopoly-web.version :as version]))

;; ======= The worker's script =================

(def ^:private script-address "/js/worker/worker.js")

(defonce ^:private download (atom nil))
(defonce ^:private script-url (atom nil))

(defn- fetch-script []
  (-> (js/fetch script-address)
      (.then (fn [^js reply]
               (if (.-ok reply)
                 (.text reply)
                 (throw (js/Error. (str script-address " gave status " (.-status reply)))))))
      (.then (fn [text]
               ;; A blank reply would never say it's ready, and the host
               ;; answers with the page when a file is missing
               (when-not (re-find #"^\s*[^\s<]" text)
                 (throw (js/Error. (str script-address " isn't a script"))))
               (js/URL.createObjectURL (js/Blob. #js [text] #js {:type "text/javascript"}))))))

(defn prepare!
  "Download the worker's script, unless that's done already. Every worker
  starts from this copy, so runs go on without a connection, or when the
  site is updated. Returns a promise. After a failure, the next call tries
  again."
  []
  (or @download
      (let [promise (fetch-script)]
        (reset! download promise)
        (.then promise
               #(reset! script-url %)
               (fn [e]
                 (js/console.error e)
                 (reset! download nil)))
        promise)))

(defn- start-worker [on-message on-error]
  ;; In development, the address gives recompiled code
  (let [worker (js/Worker. (if config/debug? script-address @script-url))]
    (set! (.-onmessage worker) #(on-message (.-data %)))
    (set! (.-onerror worker) on-error)
    {:post!      #(.postMessage worker %)
     :terminate! #(.terminate worker)}))

;; ======= Runs ================================

(defn- batches
  "The jobs for each worker of a run, in order."
  [{:keys [kind seeds] :as job} batch-size]
  (case kind
    :games (map #(assoc job :seeds (vec %)) (partition-all batch-size seeds))
    :watch [job]))

(defn start!
  "Run a job, one worker at a time. Returns a function that stops it.

  on-results gets a vector of new results, a few times a second at most.
  on-end gets {:status :message :line :reload?} once, after the last results.
  The status is :done, :stopped or :failed. With reload? true, no run can work
  until the page is loaded again."
  [{:keys [job on-results on-end prepare spawn batch-size tick-ms max-ticks flush-ms]
    :or   {prepare    prepare!
           spawn      start-worker
           batch-size 50
           tick-ms    1000
           max-ticks  30
           flush-ms   250}}]
  (let [run (atom {:batches     (batches job batch-size)
                   :worker      nil
                   :worker-id   nil   ; tells the current worker from ended ones
                   :ticker      nil   ; interval that notices a stuck game
                   :results     []    ; not handed over yet
                   :flush-timer nil
                   :ended?      false})]
    (letfn [(flush! []
              (let [{:keys [results flush-timer]} @run]
                (js/clearTimeout flush-timer)
                (swap! run assoc :results [] :flush-timer nil)
                (when (seq results)
                  (on-results results))))

            (end-worker! []
              (let [{:keys [worker ticker]} @run]
                (js/clearInterval ticker)
                (swap! run assoc :worker nil :worker-id nil :ticker nil)
                (when worker
                  ((:terminate! worker)))))

            (end! [status & {:keys [message line reload?] :or {reload? false}}]
              (when-not (:ended? @run)
                (swap! run assoc :ended? true)
                (end-worker!)
                (try
                  (flush!)
                  (finally
                    (on-end {:status status :message message :line line :reload? reload?})))))

            ;; Ticks and not the time, because a phone that sleeps pauses the
            ;; worker and the ticks, but not the clock
            (restart-ticks! []
              (js/clearInterval (:ticker @run))
              (let [ticks (volatile! 0)]
                (swap! run assoc :ticker
                       (js/setInterval
                        #(when (= max-ticks (vswap! ticks inc))
                           (end! :failed :message "The run got stuck for 30 seconds, so it was stopped."))
                        tick-ms))))

            (receive! [batch {:keys [type value version message line]}]
              (restart-ticks!)
              (case type
                :ready    (if (= version/id version)
                            ((:post! (:worker @run)) (pr-str batch))
                            (end! :failed :message "The site was updated. Reload the page and try again." :reload? true))
                :progress nil
                :result   (do
                            (swap! run update :results conj value)
                            (when-not (:flush-timer @run)
                              (swap! run assoc :flush-timer (js/setTimeout flush! flush-ms))))
                :finished (next-batch!)
                :error    (end! :failed :message message :line line)))

            (cannot-run! [^js error]
              ;; The browser doesn't log errors from a worker that's ended right away
              (js/console.error (or (.-message error) error))
              (end! :failed :message "Couldn't run the games. Reload the page and try again." :reload? true))

            (next-batch! []
              (end-worker!)
              (if-let [[batch & others] (seq (:batches @run))]
                (let [id       (js-obj)
                      current? #(identical? id (:worker-id @run))]
                  (swap! run assoc :batches others :worker-id id)
                  (try
                    (let [worker (spawn #(when (current?) (receive! batch (edn/read-string %)))
                                        #(when (current?) (cannot-run! %)))]
                      (swap! run assoc :worker worker))
                    (catch :default e
                      (cannot-run! e))))
                (end! :done)))]
      (.then (prepare)
             #(when-not (:ended? @run) (next-batch!))
             #(end! :failed :message "Couldn't load the games. Check your connection and try again."))
      #(end! :stopped))))
