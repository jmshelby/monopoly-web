(ns jmshelby.monopoly-web.strategies
  "The strategies a player can use, and their settings. This is the
  only place that knows where strategies come from.

  An entry has an :id, :label, :description and :difficulty, plus
  either a :decide function, or :settings and :make-decide, a function
  from a settings map to a decide function.

  A setting has a :key, :label, :kind and :default. The kinds are
  :number (with :min, :max and :step), :choice (with :options, a list
  of [value label]) and :toggle."
  (:require
   [jmshelby.monopoly.players.registry :as registry]))

(def ^:dynamic *site-entries*
  "Strategies defined on the site, listed after the engine's own."
  [])

(def default-id registry/default-profile)

(defn entries []
  (into registry/profiles *site-entries*))

(defn entry
  "The entry with this id, or nil."
  [id]
  (first (filter #(= id (:id %)) (entries))))

(defn- clean-value [{:keys [kind default options] :as setting} value]
  (case kind
    :number (if (and (number? value) (not (js/isNaN value)))
              (-> value (max (:min setting)) (min (:max setting)))
              default)
    :choice (if (some #(= value (first %)) options) value default)
    :toggle (if (boolean? value) value default)))

(defn clean-settings
  "A valid value for each of the strategy's settings: the given one,
  brought within its limits, or the default if it can't be used."
  [id settings]
  (into {}
        (for [{:keys [key] :as setting} (:settings (entry id))]
          [key (clean-value setting (get settings key))])))

(defn default-settings [id]
  (into {} (map (juxt :key :default)) (:settings (entry id))))

(defn decide-fn
  "The decide function for a strategy with these settings. Throws on an
  unknown id."
  [id settings]
  (let [{:keys [decide make-decide]} (entry id)]
    (cond
      make-decide (make-decide (clean-settings id settings))
      decide      decide
      :else       (throw (ex-info "Unknown strategy" {:strategy id})))))
