(ns jmshelby.monopoly-web.runner
  "Runs games in the background, so the page stays smooth. A long run is
  shared by several workers. Each gets a new game as soon as it's done with
  one, so faster ones play more of them.

  The plan is to divide the work with core.async channels one day:
  https://github.com/jmshelby/monopoly-web/issues/20"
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

(defn pool-size
  "How many workers to use at most, on a device with this many cores. One
  core is left for the page. Phones and tablets have less memory, and get
  hot."
  [cores touch?]
  (cond-> (max 1 (dec cores))
    touch? (min 2)))

(defn- default-pool-size []
  (pool-size js/navigator.hardwareConcurrency
             (.-matches (js/matchMedia "(pointer: coarse)"))))

(defn- games
  "What the workers of a run have to do, one message each."
  [{:keys [kind seeds] :as job}]
  (case kind
    :games (map #(-> job (dissoc :seeds) (assoc :kind :game :seed %)) seeds)
    :watch [job]))

(defn start!
  "Run a job. Returns a function that stops it.

  on-results gets a vector of new results, a few times a second at most.
  They come in the order the games finish.
  on-end gets {:status :message :line :reload?} once, after the last results.
  The status is :done, :stopped or :failed. With reload? true, no run can work
  until the page is loaded again."
  [{:keys [job on-results on-end prepare spawn max-workers tick-ms max-ticks flush-ms]
    :or   {prepare   prepare!
           spawn     start-worker
           tick-ms   1000
           max-ticks 30
           flush-ms  250}}]
  (let [run (atom {:queue       (into #queue [] (games job))  ; not given to a worker yet
                   :workers     {}    ; id -> {:worker :playing? :ticker}, the ones that haven't ended
                   :results     []    ; not handed over yet
                   :flush-timer nil
                   :ended?      false})]
    (letfn [(flush! []
              (let [{:keys [results flush-timer]} @run]
                (js/clearTimeout flush-timer)
                (swap! run assoc :results [] :flush-timer nil)
                (when (seq results)
                  (on-results results))))

            (end-worker! [id]
              (let [{:keys [worker ticker]} (get-in @run [:workers id])]
                (js/clearInterval ticker)
                (swap! run update :workers dissoc id)
                (when worker
                  ((:terminate! worker)))))

            (end! [status & {:keys [message line reload?] :or {reload? false}}]
              (when-not (:ended? @run)
                (swap! run assoc :ended? true)
                (run! end-worker! (keys (:workers @run)))
                (try
                  (flush!)
                  (finally
                    (on-end {:status status :message message :line line :reload? reload?})))))

            ;; Ticks and not the time, because a phone that sleeps pauses the
            ;; worker and the ticks, but not the clock
            (restart-ticks! [id]
              (js/clearInterval (get-in @run [:workers id :ticker]))
              (let [ticks (volatile! 0)]
                (swap! run assoc-in [:workers id :ticker]
                       (js/setInterval
                        #(when (= max-ticks (vswap! ticks inc))
                           (end! :failed :message "The run got stuck for 30 seconds, so it was stopped."))
                        tick-ms))))

            (next-game! [id]
              (if-let [game (peek (:queue @run))]
                (do
                  (swap! run #(-> %
                                  (update :queue pop)
                                  (assoc-in [:workers id :playing?] true)))
                  ((:post! (get-in @run [:workers id :worker])) (pr-str game)))
                (do
                  (end-worker! id)
                  ;; Workers that are still starting aren't needed anymore
                  (when-not (some :playing? (vals (:workers @run)))
                    (end! :done)))))

            (receive! [id {:keys [type value version message line]}]
              (restart-ticks! id)
              (case type
                :ready    (if (= version/id version)
                            (next-game! id)
                            (end! :failed :message "The site was updated. Reload the page and try again." :reload? true))
                :progress nil
                :result   (do
                            (swap! run update :results conj value)
                            (when-not (:flush-timer @run)
                              (swap! run assoc :flush-timer (js/setTimeout flush! flush-ms)))
                            (next-game! id))
                :error    (end! :failed :message message :line line)))

            (cannot-run! [^js error]
              ;; The browser doesn't log errors from a worker that's ended right away
              (js/console.error (or (.-message error) error))
              (end! :failed :message "Couldn't run the games. Reload the page and try again." :reload? true))

            (add-worker! [id]
              (let [current? #(contains? (:workers @run) id)]
                (swap! run assoc-in [:workers id] {:playing? false})
                (try
                  (let [worker (spawn #(when (current?) (receive! id (edn/read-string %)))
                                      #(when (current?) (cannot-run! %)))]
                    (swap! run assoc-in [:workers id :worker] worker))
                  (catch :default e
                    (cannot-run! e)))))

            (start-workers! []
              (if-let [queue (not-empty (:queue @run))]
                (doseq [id (range (min (or max-workers (default-pool-size))
                                       (count queue)))
                        :while (not (:ended? @run))]
                  (add-worker! id))
                (end! :done)))]
      (.then (prepare)
             #(when-not (:ended? @run) (start-workers!))
             #(end! :failed :message "Couldn't load the games. Check your connection and try again."))
      #(end! :stopped))))
