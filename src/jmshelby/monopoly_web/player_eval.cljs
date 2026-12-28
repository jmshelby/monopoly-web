(ns jmshelby.monopoly-web.player-eval
  (:require
   [sci.core :as sci]
   [sci.lang]
   [clojure.set :as set]
   [clojure.string :as str]
   [clojure.walk :as walk]
   [jmshelby.monopoly.rng :as rng]
   [jmshelby.monopoly.util :as util]
   [jmshelby.monopoly.core :as core]
   [jmshelby.monopoly-web.decisions :as decisions]))

(def ^:private max-message-length 300)

(defn- cut [s max-length]
  (if (< max-length (count s))
    ;; Without half an emoji at the end
    (str (str/replace (subs s 0 (dec max-length)) #"[\ud800-\udbff]$" "") "…")
    s))

(defn- shown
  "A value as text. Not all of it, because it could be as big as the whole game state."
  [x]
  (binding [*print-level* 3
            *print-length* 5]
    (pr-str x)))

(defn- nil-thrown?
  "The evaluator reads the message of whatever is thrown, which fails for nil.
  Every browser words that error differently."
  [e]
  (and (instance? js/TypeError e)
       (re-find #"(null|undefined).*\bmessage\b|\bmessage\b.*(null|undefined)" (str (ex-message e)))))

(defn- error-text [message thrown]
  (or (when (nil-thrown? thrown)
        "The code threw nil, or read .-message from nil")
      (some #(when (and (string? %) (not (str/blank? %))) %) [message thrown])
      (when-let [data (ex-data thrown)]
        (str "The code threw an error with no message: " (shown data)))
      (when (instance? js/Error thrown)
        (str thrown))
      (str "The code threw " (shown thrown))))

(defn- describe-error
  "What went wrong in player code, as {:message :line}. The line is nil when it isn't known."
  [e]
  (let [{:keys [type line] :edamame/keys [opened-delimiter-loc]} (ex-data e)
        ;; The evaluator wraps what was thrown, to add the line
        thrown (if (and (= :sci/error type) (some? (ex-cause e))) (ex-cause e) e)]
    {:message (error-text (ex-message e) thrown)
     ;; A bracket that's never closed is only noticed at the end of the code,
     ;; so point to where it was opened
     :line (or (:row opened-delimiter-loc) line)}))

(defn- readable-error
  "What went wrong, with the line if it's known."
  [e]
  (let [{:keys [message line]} (describe-error e)
        where (when line (str " (line " line ")"))]
    (str (cut message (- max-message-length (count where))) where)))

;; The engine has no repeatable version of these two

(defn- seeded-random-sample
  ([prob] (filter (fn [_] (< (rng/rand) prob))))
  ([prob coll] (filter (fn [_] (< (rng/rand) prob)) coll)))

(defn- seeded-random-uuid []
  (uuid (str/replace "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx" #"[xy]"
                     (fn [digit]
                       (.toString (if (= "x" digit)
                                    (rng/rand-int 16)
                                    (+ 8 (rng/rand-int 4)))
                                  16)))))

;; Lab code prints to the browser's console, one line for each call. These
;; two belong to the evaluator, so printing elsewhere on the page is the same.
(sci/alter-var-root sci/print-fn (constantly (fn [text] (js/console.log text))))
(sci/alter-var-root sci/print-newline (constantly false))

(defn- never-throwing
  "This print function, except that it says why if something can't be printed."
  [print]
  (fn [& xs]
    (try
      (apply print xs)
      (catch :default e
        (@sci/print-fn (str "Couldn't print this: " (readable-error e)))))))

(def ^:private print-fns
  (update-vals (sci/eval-string "{'println println, 'print print, 'prn prn, 'pr pr}")
               never-throwing))

;; Create a SCI context with the namespaces needed by player code
(defn create-sci-context []
  (let [;; Define the utility functions map once
        util-fns {'player-by-id util/player-by-id
                  'owned-properties util/owned-properties
                  'owned-property-details util/owned-property-details
                  'street-group-counts util/street-group-counts
                  'potential-house-purchases util/potential-house-purchases
                  'half util/half
                  'rcompare util/rcompare
                  'sum util/sum
                  'other-players util/other-players
                  'current-player util/current-player
                  'has-bail-card? util/has-bail-card?
                  'unmortgage-cost util/unmortgage-cost
                  'mortgage-interest-fee util/mortgage-interest-fee}
        ;; Define the set functions map once
        set-fns {'difference set/difference
                 'union set/union
                 'intersection set/intersection}
        ;; Randomness that repeats from a game's seed
        random-fns {'rand rng/rand
                    'rand-int rng/rand-int
                    'rand-nth rng/rand-nth
                    'shuffle rng/shuffle
                    'random-sample seeded-random-sample
                    'random-uuid seeded-random-uuid}]
    (sci/init {:namespaces {'clojure.core (merge random-fns print-fns)
                            'clojure.set set-fns
                            'set set-fns  ;; Add alias
                            'jmshelby.monopoly.util util-fns
                            'util util-fns}  ;; Add alias
               :classes {'js goog/global :allow :all}
               :bindings {'*ns* (sci/create-ns 'user nil)}})))

(defn- strip-ns-form
  "Remove the ns form from the code string since we provide namespaces via SCI context.
   This is a simple heuristic that removes everything before the first line that starts with (def.
   Line breaks stay, so that errors give the right line numbers."
  [code-str]
  (let [blank (fn [s] (str/replace s #"[^\n]" ""))
        first-def-idx (->> [(.search code-str #"(?m)^\(def")
                            ;; If no line starts with a def, try anywhere
                            (.indexOf code-str "(def")]
                           (remove neg?)
                           first)]
    (if first-def-idx
      (str (blank (subs code-str 0 first-def-idx)) (subs code-str first-def-idx))
      ;; Otherwise just try removing the ns form with a simple regex
      (str/replace code-str #"(?s)^\s*\(ns\s+.*?\n\n" blank))))

(defn- check-decision [game-state player-id method params decision]
  (when-let [problem (decisions/problem game-state player-id method params decision)]
    (throw (ex-info (str "decide returned " (cut (shown decision) 100) " for " method ". " problem) {}))))

(defn- with-readable-errors
  "The decide function, throwing only errors with a message that names the line, if it's known."
  [decide-fn]
  (fn [game-state player-id method params]
    (try
      ;; Realize lazy parts of the decision here, or their errors would escape this
      (let [decision (walk/postwalk identity (decide-fn game-state player-id method params))]
        (check-decision game-state player-id method params decision)
        decision)
      (catch :default e
        (throw (ex-info (readable-error e) {} e))))))

(defn- function-in
  "The function that x is or names, or nil. Follows only a few names, in case they go in circles."
  [x]
  (->> (iterate #(if (instance? sci.lang/Var %) @% %) x)
       (take 5)
       (filter #(or (fn? %) (instance? MultiFn %)))
       first))

(defn compile-player
  "Turn player code into {:decide f}, or {:error {:message :line}} if there's something wrong with it."
  [code-str]
  (try
    (let [ctx  (create-sci-context)
          ;; Text files can start with an invisible mark
          code (str/replace code-str #"^\ufeff" "")
          ;; Random values set while the code loads are the same every time it's loaded
          {:keys [ns]} (binding [rng/*rng* (rng/make 0)]
                         (sci/eval-string+ ctx code))
          {decide :val} (sci/eval-string+ ctx "(clojure.core/resolve 'decide)" {:ns ns})]
      (if-let [decide-fn (function-in decide)]
        {:decide (with-readable-errors decide-fn)}
        {:error {:message "Your code needs a function called decide." :line nil}}))
    (catch :default e
      {:error (update (describe-error e) :message cut max-message-length)})))

;; Evaluate player code and extract the decide function
(defn eval-player-code
  "Evaluates the player code string and returns the decide function.
   Returns nil if evaluation fails or decide function is not found."
  [code-str]
  (try
    (let [ctx (create-sci-context)
          ;; Strip ns form since we provide namespaces manually
          code-without-ns (strip-ns-form code-str)]
      (try
        ;; Evaluate the code in the SCI context
        (sci/eval-string* ctx code-without-ns)
        (catch :default e
          (js/console.error "Error evaluating player code:" e)
          (js/console.error "Error message:" (ex-message e))
          ;; Show line/column if available
          (when (.-data e)
            (let [data (.-data e)
                  error-line (get data :line)
                  error-col (get data :column)]
              (when error-line
                (js/console.error "Error at line:" error-line "column:" error-col))))
          (throw e)))

      ;; Try to get the decide function from the context
      (let [decide-fn (try
                        (sci/eval-string* ctx "decide")
                        (catch :default e
                          (js/console.error "Couldn't find decide function:" e)
                          nil))]
        (if (fn? decide-fn)
          (do
            (js/console.log "Successfully extracted decide function")
            decide-fn)
          (do
            (js/console.error "decide is not a function:" (type decide-fn))
            nil))))
    (catch :default e
      (js/console.error "Error evaluating player code:" e)
      (js/console.error "Error details:" (ex-message e))
      nil)))

;; Wrapper to make the evaluated decide function compatible with the game engine
(defn create-player-fn
  "Creates a player function from evaluated code that's compatible with the game engine."
  [code-str]
  (when-let [decide-fn (eval-player-code code-str)]
    (fn [game-state player-id method params]
      (decide-fn game-state player-id method params))))

;; Run a game to completion from initial state (similar to rand-game-end-state)
(defn- run-game-from-state
  "Run a game to completion from an initial state. Returns final game state."
  [initial-state safety-threshold]
  (letfn [(safe-advance [state iteration]
            (try
              (let [next-state (core/advance-board state)]
                {:state next-state :exception nil})
              (catch :default e
                {:state state
                 :exception {:message (.-message e)
                            :type (str (type e))
                            :iteration iteration
                            :last-transaction (last (:transactions state))
                            :current-player (get-in state [:current-turn :player])
                            :player-cash (->> state :players
                                             (map #(vector (:id %) (select-keys % [:cash :status])))
                                             (into {}))}})))]
    (loop [current-state initial-state
           iteration-count 0]
      (let [{:keys [state exception]} (safe-advance current-state iteration-count)]
        (cond
          ;; Exception occurred
          exception
          (assoc current-state :exception exception)

          ;; Game completed normally
          (= :complete (:status state))
          state

          ;; Failsafe - too many iterations
          (>= iteration-count safety-threshold)
          (assoc state :failsafe-stop true :iterations iteration-count)

          ;; Continue the game
          :else
          (recur state (inc iteration-count)))))))

;; Run a single game with custom player logic
(defn run-custom-game
  "Run a single game with 1 custom player against the given opponents.
   The custom player is placed in a random seat each game.
   custom-player-fn: the player decision function for the custom player
   opponents: vector of opponent profile ids (default 3 steady players)
   safety-threshold: maximum iterations before stopping (default 2000)"
  ([custom-player-fn] (run-custom-game custom-player-fn [:steady :steady :steady]))
  ([custom-player-fn opponents] (run-custom-game custom-player-fn opponents 2000))
  ([custom-player-fn opponents safety-threshold]
   (let [opponents (vec opponents)
         ;; Randomly choose which seat gets the custom player
         custom-player-position (rand-int (inc (count opponents)))
         specs (vec (concat (subvec opponents 0 custom-player-position)
                            [{:profile :custom :function custom-player-fn}]
                            (subvec opponents custom-player-position)))
         initial-state (core/init-game-state specs)
         ;; Track which player is the custom player
         custom-player-id (:id (nth (:players initial-state) custom-player-position))
         initial-state-with-custom (assoc initial-state :custom-player-id custom-player-id)]
     (run-game-from-state initial-state-with-custom safety-threshold))))
