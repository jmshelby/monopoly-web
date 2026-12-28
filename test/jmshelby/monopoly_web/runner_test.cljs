(ns jmshelby.monopoly-web.runner-test
  (:require
   [cljs.test :refer [async deftest is testing]]
   [clojure.edn :as edn]
   [jmshelby.monopoly-web.runner :as runner]
   [jmshelby.monopoly-web.version :as version]))

;; ======= Pretend workers =====================

(defn- fake-spawn
  "A :spawn whose workers only do what the test tells them to. The workers
  atom keeps all of them, first to last."
  [workers]
  (fn [on-message on-error]
    (is (not-any? #(deref (:alive? %)) @workers) "a worker is ended before the next one starts")
    (let [worker {:reply! #(on-message (pr-str %))
                  :break! #(on-error #js {:message "broken"})
                  :alive? (atom true)
                  :jobs   (atom [])}]
      (swap! workers conj worker)
      {:post!      #(swap! (:jobs worker) conj (edn/read-string %))
       :terminate! #(reset! (:alive? worker) false)})))

(defn- busy-spawn
  "Like fake-spawn, but its workers do their job by themselves. The result of
  a game is its seed."
  [workers]
  (let [spawn (fake-spawn workers)]
    (fn [on-message on-error]
      (let [controls         (spawn on-message on-error)
            {:keys [reply!]} (peek @workers)]
        (js/setTimeout #(reply! {:type :ready :version version/id}))
        (update controls :post!
                (fn [post!]
                  (fn [text]
                    (post! text)
                    (js/setTimeout
                     (fn []
                       (doseq [seed (:seeds (edn/read-string text))]
                         (reply! {:type :result :value seed}))
                       (reply! {:type :finished}))))))))))

(defn- start
  "Start a run with pretend workers. Its :events are everything it hands
  over, in order: [:results vector] or [:end map]."
  [opts]
  (let [workers (atom [])
        events  (atom [])]
    {:workers workers
     :events  events
     :stop!   (runner/start! (merge {:job        {:kind :games :players [{:id "a"}] :seeds [1 2 3 4 5]}
                                     :on-results #(swap! events conj [:results %])
                                     :on-end     #(swap! events conj [:end %])
                                     :prepare    #(js/Promise.resolve)
                                     :spawn      ((:spawn opts fake-spawn) workers)
                                     :flush-ms   5}
                                    (dissoc opts :spawn)))}))

(defn- reply!
  "Have the run's latest worker send these messages."
  [{:keys [workers]} & messages]
  (run! (:reply! (peek @workers)) messages))

(def ^:private ready {:type :ready :version version/id})
(def ^:private finished {:type :finished})
(defn- result [value] {:type :result :value value})

(defn- alive [{:keys [workers]}]
  (count (filter #(deref (:alive? %)) @workers)))

(defn- results [{:keys [events]}]
  (mapcat second (filter #(= :results (first %)) @events)))

(defn- ends [{:keys [events]}]
  (map second (filter #(= :end (first %)) @events)))

(def ^:private done    {:status :done :message nil :line nil :reload? false})
(def ^:private stopped {:status :stopped :message nil :line nil :reload? false})
(defn- failed [message] {:status :failed :message message :line nil :reload? false})
(defn- needs-reload [message] (assoc (failed message) :reload? true))

;; ======= Waiting =============================

(defn- wait [ms]
  (js/Promise. (fn [resolve] (js/setTimeout resolve ms))))

(defn- wait-for-end
  ([run] (wait-for-end run 1000))
  ([run tries]
   (cond
     (seq (ends run)) (js/Promise.resolve)
     (zero? tries)    (js/Promise.reject "the run never ended")
     :else            (.then (wait 2) #(wait-for-end run (dec tries))))))

(defn- in-order
  "Take each step when the promise from the one before it is done."
  [test-done & steps]
  (-> (reduce #(.then %1 %2) (js/Promise.resolve) steps)
      (.catch #(is (nil? %) "a step threw an error"))
      (.then test-done)))

;; ======= Runs ================================

(deftest replaces-the-worker-every-50-games
  (async test-done
    (let [job {:kind :games :players [{:id "a"}] :seeds (range 120) :code "x"}
          run (start {:job job :spawn busy-spawn})]
      (in-order test-done
        #(wait-for-end run)
        #(wait 20)
        (fn []
          (let [jobs (map (comp deref :jobs) @(:workers run))]
            (is (= [1 1 1] (map count jobs)))
            (is (= [50 50 20] (map (comp count :seeds first) jobs)))
            (is (every? #(= (dissoc job :seeds) (dissoc (first %) :seeds)) jobs)))
          (is (= (range 120) (results run)))
          (is (= [done] (ends run)))
          (is (= [:end done] (peek @(:events run))))
          (is (zero? (alive run))))))))

(deftest watching-takes-one-worker
  (async test-done
    (let [job {:kind :watch :players [{:id "a"}] :seed 7}
          run (start {:job job})]
      (in-order test-done
        #(wait 0)
        (fn []
          (reply! run ready)
          (is (= [job] @(:jobs (first @(:workers run)))))
          (reply! run {:type :progress} {:type :progress} (result {:frames []}) finished)
          (is (= [[:results [{:frames []}]] [:end done]] @(:events run)))
          (is (= 1 (count @(:workers run))))
          (is (zero? (alive run))))))))

(deftest a-run-without-games-is-done
  (async test-done
    (let [run (start {:job {:kind :games :players [] :seeds []}})]
      (in-order test-done
        #(wait 0)
        (fn []
          (is (= [[:end done]] @(:events run)))
          (is (empty? @(:workers run))))))))

(deftest results-are-batched
  (async test-done
    (let [run (start {:flush-ms 20})]
      (in-order test-done
        #(wait 0)
        (fn []
          (reply! run ready)
          (apply reply! run (map result (range 10)))
          (is (empty? @(:events run))))
        #(wait 40)
        (fn []
          (is (= [[:results (range 10)]] @(:events run)))
          (is (vector? (second (first @(:events run)))))
          (reply! run (result 10)))
        #(wait 40)
        (fn []
          (is (= [[:results (range 10)] [:results [10]]] @(:events run)))
          ((:stop! run))
          (is (= [:end stopped] (peek @(:events run)))))))))

;; ======= Stopping ============================

(deftest stop-keeps-results
  (async test-done
    (let [run (start {:flush-ms 10})]
      (in-order test-done
        #(wait 0)
        (fn []
          (reply! run ready (result :a) (result :b) (result :c))
          ((:stop! run))
          (is (= [[:results [:a :b :c]] [:end stopped]] @(:events run)))
          (is (zero? (alive run)))
          (reply! run (result :d) finished {:type :error :message "bad" :line 1})
          ((:break! (first @(:workers run))))
          ((:stop! run)))
        #(wait 30)
        (fn []
          (is (= [[:results [:a :b :c]] [:end stopped]] @(:events run)))
          (is (= 1 (count @(:workers run)))))))))

(deftest stopping-from-on-results
  (async test-done
    (let [stop! (atom nil)
          given (atom [])
          run   (start {:on-results #(do (swap! given conj %) (@stop!))})]
      (reset! stop! (:stop! run))
      (in-order test-done
        #(wait 0)
        #(reply! run ready (result :a))
        #(wait 20)
        (fn []
          (is (= [[:a]] @given))
          (is (= [stopped] (ends run)))
          (is (zero? (alive run))))))))

(deftest stop-while-starting
  (async test-done
    (let [prepared (atom nil)
          early    (start {:prepare #(js/Promise. (fn [resolve] (reset! prepared resolve)))})
          starting (start {})]
      (in-order test-done
        #(wait 0)
        (fn []
          ((:stop! early))
          (is (= [[:end stopped]] @(:events early)))
          (@prepared)

          (is (= 1 (alive starting)))
          ((:stop! starting))
          (is (= [[:end stopped]] @(:events starting)))
          (is (zero? (alive starting)))
          (reply! starting ready)
          (is (empty? @(:jobs (first @(:workers starting))))))
        #(wait 20)
        (fn []
          (is (empty? @(:workers early)))
          (is (= [[:end stopped]] @(:events early)))
          (is (= [[:end stopped]] @(:events starting))))))))

;; ======= Failures ============================

(defn- ignoring-errors [f]
  (try (f) (catch :default _)))

(deftest the-end-comes-once-even-if-the-page-has-errors
  (async test-done
    (let [endings {:stopped #((:stop! %))
                   :done    #(reply! % finished)
                   :failed  #(reply! % {:type :error :message "bad" :line 1})}
          start   (fn [throws]
                    (let [events (atom [])
                          note   (fn [kind]
                                   (fn [value]
                                     (swap! events conj [kind value])
                                     (when (throws kind)
                                       (throw (js/Error. "a mistake on the page")))))]
                      (assoc (start {:on-results (note :results) :on-end (note :end) :flush-ms 10000})
                             :events events)))
          runs    (doall (for [status (keys endings)
                               throws [#{:results} #{:end} #{:results :end}]]
                           [status throws (start throws)]))]
      (in-order test-done
        #(wait 0)
        (fn []
          (doseq [[status throws run] runs]
            (testing (str status " when these throw: " throws)
              (reply! run ready (result :a))
              (ignoring-errors #((endings status) run))
              (is (= [:results [:a]] (first @(:events run))))
              (is (= [status] (map :status (ends run))))
              (is (zero? (alive run)))
              (ignoring-errors (:stop! run))
              (is (= 2 (count @(:events run)))))))))))

(deftest failures-end-the-run
  (async test-done
    (let [js-error  js/console.error
          logged    (atom [])
          lab       (start {})
          broken    (start {})
          outdated  (start {})
          no-worker (start {:spawn (fn [_] (fn [_ _] (throw (js/Error. "Not allowed"))))})
          offline   (start {:prepare #(js/Promise.reject (js/Error. "Failed to fetch"))})]
      (set! js/console.error #(swap! logged conj %))
      (in-order (fn []
                  (set! js/console.error js-error)
                  (test-done))
        #(wait 0)
        (fn []
          (reply! lab ready (result :a) {:type :error :message "bad" :line 4} (result :b) finished)
          (reply! broken ready (result :a))
          ((:break! (first @(:workers broken))))
          (reply! outdated {:type :ready :version "another"}))
        #(wait 20)
        (fn []
          (is (= [[:results [:a]] [:end (assoc (failed "bad") :line 4)]] @(:events lab)))
          (is (= [[:results [:a]]
                  [:end (needs-reload "Couldn't run the games. Reload the page and try again.")]]
                 @(:events broken)))
          (is (= [[:end (needs-reload "The site was updated. Reload the page and try again.")]]
                 @(:events outdated)))
          (is (empty? @(:jobs (first @(:workers outdated)))))
          (is (= [[:end (needs-reload "Couldn't run the games. Reload the page and try again.")]]
                 @(:events no-worker)))
          (is (= ["Not allowed" "broken"] @logged) "the reasons are in the console")
          (is (= [[:end (failed "Couldn't load the games. Check your connection and try again.")]]
                 @(:events offline)))
          (is (empty? @(:workers offline)))
          (doseq [run [lab broken outdated]]
            (is (= 1 (count @(:workers run))))
            (is (zero? (alive run)))))))))

(def ^:private stuck
  (failed "The run got stuck for 30 seconds, so it was stopped."))

(deftest a-stuck-game-times-out
  (async test-done
    (let [silent (start {:tick-ms 5 :max-ticks 4})
          slow   (start {:tick-ms 5 :max-ticks 4 :flush-ms 10000})]
      (in-order test-done
        #(wait 0)
        (fn []
          (reply! silent ready)
          (reply! slow ready (result :a)))
        #(wait-for-end silent)
        #(wait-for-end slow)
        (fn []
          (is (= [[:end stuck]] @(:events silent)))
          (is (= [[:results [:a]] [:end stuck]] @(:events slow)))
          (is (zero? (alive silent)))
          (is (zero? (alive slow))))))))

(deftest a-worker-that-is-still-starting-is-not-stuck
  (async test-done
    (let [run (start {:tick-ms 2 :max-ticks 2 :batch-size 1})]
      (in-order test-done
        #(wait 0)
        #(wait 40)
        (fn []
          (is (empty? @(:events run)))
          (reply! run ready (result :a) finished)
          (is (= 2 (count @(:workers run)))))
        #(wait 40)
        (fn []
          (is (empty? (ends run)) "the count starts again with the next worker")
          ((:stop! run)))))))

(deftest any-message-shows-that-a-game-is-not-stuck
  (async test-done
    (let [run          (start {:tick-ms 10 :max-ticks 10})
          keep-sending (fn [message]
                         (fn []
                           (reduce (fn [so-far _]
                                     (.then so-far (fn [] (reply! run message) (wait 30))))
                                   (js/Promise.resolve)
                                   (range 6))))]
      (in-order test-done
        #(wait 0)
        #(reply! run ready)
        (keep-sending {:type :progress})
        #(is (empty? (ends run)))
        (keep-sending (result :a))
        #(is (empty? (ends run)))
        #(wait-for-end run)
        #(is (= [stuck] (ends run)))))))

(deftest sleeping-is-not-a-timeout
  (async test-done
    (let [run      (start {:tick-ms 10 :max-ticks 20})
          date-now js/Date.now
          perf-now js/performance.now
          hour     (* 60 60 1000)]
      (in-order (fn []
                  (set! js/Date.now date-now)
                  (set! js/performance.now perf-now)
                  (test-done))
        #(wait 0)
        #(reply! run ready)
        #(wait 15)
        (fn []
          (set! js/Date.now #(+ hour (date-now)))
          (set! js/performance.now #(+ hour (.call perf-now js/performance)))
          (is (< (- hour 1000) (- (js/Date.now) (date-now)))))
        #(wait 40)
        (fn []
          (is (empty? (ends run)))
          (reply! run (result :a) finished)
          (is (= [[:results [:a]] [:end done]] @(:events run))))))))

;; ======= The worker's script =================

(defn- script [text]
  #(js/Promise.resolve (js/Response. text #js {:headers #js {"content-type" "text/javascript"}})))

(deftest the-script-is-downloaded-once
  (async test-done
    (let [js-fetch  js/fetch
          js-error  js/console.error
          logged    (atom [])
          asked-for (atom [])
          replies   (atom [#(js/Promise.reject (js/TypeError. "Failed to fetch"))
                           #(js/Promise.resolve (js/Response. "Not found" #js {:status 404}))
                           ;; What the host sends for a file that doesn't exist
                           #(js/Promise.resolve
                             (js/Response. "\n<!DOCTYPE html>\n<html></html>"
                                           #js {:headers #js {"content-type" "text/html"}}))
                           #(js/Promise.resolve (js/Response. nil #js {:status 204}))
                           (script "")
                           (script "\n ")
                           (script "play()")])
          prepare   #(.then (runner/prepare!) (constantly :ready) (constantly :failed))
          run-games #(let [run (start {:prepare runner/prepare! :spawn busy-spawn
                                       :batch-size 3 :job {:kind :games :players [] :seeds (range %)}})]
                       (.then (wait-for-end run) (constantly run)))]
      (set! js/globalThis.fetch
            (fn [address]
              (let [[reply & others] @replies]
                (swap! asked-for conj address)
                (reset! replies others)
                (reply))))
      (set! js/console.error #(swap! logged conj (ex-message %)))
      (in-order (fn []
                  (set! js/globalThis.fetch js-fetch)
                  (set! js/console.error js-error)
                  (test-done))
        prepare
        #(is (= :failed %) "no connection")
        prepare
        #(is (= :failed %) "an error from the host")
        prepare
        #(is (= :failed %) "a page instead of the script")
        prepare
        #(is (= :failed %) "no content")
        prepare
        #(is (= :failed %) "nothing in it")
        prepare
        #(is (= :failed %) "only blanks in it")
        #(is (= (into ["Failed to fetch"
                       "/js/worker/worker.js gave status 404"]
                      (repeat 4 "/js/worker/worker.js isn't a script"))
                @logged))
        #(js/Promise.all #js [(prepare) (prepare)])
        #(is (= [:ready :ready] (js->clj %)))
        #(is (= 7 (count @asked-for)))
        #(js/Promise.all #js [(run-games 5) (run-games 2)])
        (fn [runs]
          (is (= [2 1] (map #(count @(:workers %)) runs)))
          (is (= [[done] [done]] (map ends runs)))
          (is (= (repeat 7 "/js/worker/worker.js") @asked-for)))))))
