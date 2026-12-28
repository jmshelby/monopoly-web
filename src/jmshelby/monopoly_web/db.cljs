(ns jmshelby.monopoly-web.db)

(def default-db
  {:active-panel nil
   ;; Which stop in the browser's history that's for
   :stop nil

   ;; The players that Showdown and Watch share, in playing order
   :table []
   ;; Names that are being typed, or that can't be used yet, by player id
   :name-drafts {}

   ;; The run in progress, or nil. :owner is the key its state is under
   :run nil ; {:id :owner}

   :showdown {:games       100
              ;; The screen is the setup or the results
              :setting-up? true
              ;; The rest is about the latest run. :players are the ones it started with
              :status      :idle ; or :running, :done, :stopped, :failed
              :players     []
              :results     []
              :stats       nil
              :total       0
              :message     nil
              :started-at  nil
              ;; How long the :results took
              :elapsed-ms  0}

   :watch {:status    :idle ; or :loading, :ready, :failed
           :players   []    ; the ones in this game, whatever the table is now
           :message   nil
           :reload?   false ; whether only loading the page again helps after a failure
           :data      nil   ; the recording
           :frame     0
           :playing?  false
           :fast?     false
           :heat?     false
           :tab       :moments ; or :log, :numbers
           ;; The frame the log stays at while someone reads further down in it
           :log-frame nil}

   :lab {:code        ""
         ;; Who the visitor's own player plays against
         :opponents   []
         ;; Like the one for the table
         :name-drafts {}
         ;; As typed, so it may not be a number
         :games       "100"
         ;; What a phone shows
         :tab         :code ; or :opponents, :results
         ;; The rest is about the latest run, as for a showdown
         :status      :idle
         :players     []
         :results     []
         :stats       nil
         :total       0
         :message     nil
         ;; Where in the code the run went wrong, if that's known
         :line        nil
         :reload?     false
         :started-at  nil
         :elapsed-ms  0}})
