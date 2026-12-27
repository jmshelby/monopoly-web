# Site Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the site with a modern, phone-friendly one built around Showdown (many games), Watch (one game) and the Lab, with games running off the page's thread.

**Architecture:** Pure namespaces hold players, strategies, game playing and results, and are tested in Node. A runner on the page owns one background worker at a time, replaces it every 50 games, and hands results to re-frame. New screens replace the old ones one route at a time, so the site works after every task.

**Tech Stack:** ClojureScript, shadow-cljs, reagent, re-frame, bidi/pushy, SCI, CodeMirror, plain CSS, `cljs.test` on Node, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-27-site-redesign-design.md`. The approved look is `docs/superpowers/specs/2026-12-27-site-redesign-mockup.html` ("the mockup"). Take layout, colors, sizes and copy from it. Where they differ, the spec wins.

## Global Constraints

- No change to the core `monopoly` library or its pinned sha. If something is best fixed there, work around it in one place with the comment `;; Workaround for a core issue: <what>`, and describe it in your report with steps to reproduce. Don't open issues yourself; the issue link is added to the comment later.
- One background worker alive at a time, replaced every 50 games. The 50 is set in one place.
- The page downloads the worker's script once and starts every worker from that copy.
- Games per run: 25, 50, 100, 250, 500, 750; default 100. Lab: any whole number from 1 to 750, default 100.
- At 500 games or more, show "Big runs can take 10 minutes or more, and longer on a phone."
- Games stop at 1,500 steps. A game running longer than 30 seconds is stopped with a message.
- 2 to 6 players. Names are unique within a table, at most 14 characters.
- Names in the interface: Showdown, Watch, Lab, strategies. "Replay" is only the button at the end of a watched game that plays it again. "Play" is only the play/pause control. Never "Simulate" or "profile".
- No screen names a strategy, except through the starting table and the stored sample.
- Works from 360px wide with no sideways scrolling. Touch targets at least 44px, inputs 16px.
- Randomness that affects a game goes through `jmshelby.monopoly.rng`.
- The engine repeats a game from its seed only on the same platform. Pick test seeds by running them in ClojureScript, and never copy numbers from a JVM run.
- `events.cljs` and `subs.cljs` load in Node: no DOM, localStorage or page address code in them or in anything they require.
- No code or comment refers to these planning documents, which are deleted before merge.
- Fonts and styles are served from the site. No chart library.
- No trailing whitespace (`git diff --check`).

## Review Focus

1. A phone sleeps or the tab is hidden mid-run: the run carries on afterwards and isn't reported as a 30-second timeout. (Task 4)
2. A visitor starts watching a game while a Showdown is running: the Showdown stops, keeps its results and says so. (Task 6)
3. A returning visitor has saved data that is corrupt, or names a strategy that no longer exists: the page loads with a valid table. (Task 1)
4. A returning visitor's browser has an old copy of one script after a deploy, or a page stays open across one: the page and the worker always match, or the visitor is asked to reload. (Tasks 4 and 5)
5. A visitor edits the table while its Showdown is running or finished: results keep the names and strategies they were played with. (Task 6)
6. The connection drops, or a new version goes live, during a run: the run finishes. (Tasks 4 and 6)
7. A player is named after a property, or with characters the engine's log uses ("boardwalk", "*Leo*", "B"): names show exactly as typed everywhere. (Task 3)

## Files

All under `src/jmshelby/monopoly_web/`, with tests mirrored in `test/jmshelby/monopoly_web/`.

| File | Responsibility |
|---|---|
| `strategies.cljs` | The only source of strategies and their settings |
| `table.cljs` | Players: names, colors, order, saving and restoring |
| `labels.cljs` | Readable names for squares and properties |
| `game/play.cljs` | Play one game for a Showdown or Lab run, compact result |
| `game/recording.cljs` | Record one game: frames, landings, new monopolies, numbers |
| `game/log.cljs` | The readable log and big moments, with every workaround for the engine's log |
| `game/results.cljs` | Per-player, by-strategy and turn-order results, report sections |
| `player_eval.cljs` | Existing Lab evaluator, changed to return errors |
| `worker.cljs` | Worker entry point: receives a job, posts replies |
| `runner.cljs` | Page side: starts, replaces and stops workers |
| `storage.cljs` | Safe localStorage reads and writes |
| `version.cljs` | The build's version, so the page and the worker can tell they match |
| `effects.cljs` | Effects that need a browser: runs, storage, navigation |
| `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `core.cljs` | Rewritten around the new state |
| `views/` `shell`, `parts`, `home`, `setup`, `showdown`, `board`, `chart`, `watch`, `lab` | One file per screen, plus shared parts |
| `sample.cljs` | Stored sample result and board still for the home page |
| `resources/public/css/site.css`, `resources/public/fonts/` | All styles; Jost and Inter |
| `e2e/` | Playwright tests and a small static server |

Removed by the end: `views.cljs`, `views_simple.cljs`, `styles.cljs`, `resources/public/css/old.css`, `resources/player-templates/`, `resources/public/vendor/`, `karma.conf.js`, and the direct re-com, garden and spade dependencies. re-frisk stays, for development.

## Shared data shapes

```clojure
;; Player. :strategy is an entry id, or :custom for the Lab's own player
{:id "uuid" :name "Leo" :color 1 :strategy :shark :settings {}}   ; :color 0-5

;; Job, from the page to the runner
{:kind :games  :players [player] :seeds [int] :code nil}  ; :code only for the Lab
{:kind :watch :players [player] :seed int}

;; Compact result of one game
{:seed int                 ; replays this game with players in :seats order
 :seats ["id" ...]         ; player ids in playing order
 :winner "id"              ; nil without a winner
 :sample-auctions [{:property kw :winner "id" :winning-bid int}]  ; at most 3
 ...}                      ; analyze-game-outcome's other keys, minus its transaction lists

;; Recording of one game
{:seed int :players [player]
 :frames [{:tx int :cells [int] :worth [int] :cash [int]     ; vectors in player order
           :owners {:boardwalk {:player 0 :houses 5}}}]       ; 5 houses is a hotel. :cash is 0 once bankrupt
 :moves [[tx cell] ...]
 :log [{:tx int :frame int :text "..." :moment nil}]          ; :monopoly, :bankruptcy or :rent
 :numbers [{:title string :rows [[label value]]}]             ; same shape as results/report
 :outcome {:status :won :winner "id" :message nil}}           ; or :limit, :error

;; Counting transactions: numbers start at 1. A frame's :tx is how many had happened by then.
;; A log entry's :tx is the last transaction it covers. Show an entry once frame :tx >= entry :tx.
```

---

### Task 1: Strategies and players

**Files:**
- Create: `strategies.cljs`, `table.cljs`, `storage.cljs`, and tests for the first two
- Modify: `shadow-cljs.edn`, `package.json`, `.github/workflows/pr-build.yml`

**Interfaces:**
- Produces, `strategies`: `(entries)`, `(entry id)`, `(default-settings id)`, `(clean-settings id settings)`, `(decide-fn id settings)`, `default-id`, and `*site-entries*` (dynamic, default `[]`, for strategies defined on the site)
- Produces, `table`: `(starting-table)`, `(new-player table)`, `(add-player table)`, `(remove-player table id)`, `(name-error table id name) -> string or nil`, `(rename table id name)`, `(set-strategy table id strategy)`, `(set-setting table id k v)`, `(move table id delta)`, `(shuffle-strategies table)`, `(restore data) -> table`
- Produces, `storage`: `(read-edn key) -> data or nil`, `(write-edn! key data)`; neither ever throws

An entry is `{:id :label :description :difficulty}` plus either `:decide`, or `:settings` and `:make-decide` (a function from settings to a decide function). A setting is `{:key :label :kind :default}`, where `:kind` is `:number` (with `:min :max :step`), `:choice` (with `:options [[value label]]`) or `:toggle`.

- [ ] **Step 1: Add the test build.** In `shadow-cljs.edn` add `:test {:target :node-test :output-to "target/test.js"}`. In `package.json` add `"test": "shadow-cljs compile test && node target/test.js"`. Run `npm test` in `pr-build.yml` before the build step, and move that workflow from Node 18 to 22. Change the `watch` script to `shadow-cljs watch app`; it names two builds that don't exist.

- [ ] **Step 2: Write the failing tests**

```clojure
;; strategies_test
(def tunable {:id :tunable :label "Tunable" :description "Test only." :difficulty :easy
              :settings [{:key :reserve :label "Cash to keep" :kind :number :default 200 :min 0 :max 1000 :step 50}
                         {:key :style :label "Style" :kind :choice :default :calm :options [[:calm "Calm"] [:wild "Wild"]]}]
              :make-decide (fn [settings] (fn [& _] settings))})

(deftest built-in-strategies-come-from-the-engine
  (is (= (map :id registry/profiles) (map :id (s/entries))))
  (is (every? #(and (:label %) (:description %) (:difficulty %)) (s/entries))))

(deftest site-strategies-need-only-an-entry
  (binding [s/*site-entries* [tunable]]
    (is (= :tunable (:id (last (s/entries)))))
    (is (= {:reserve 200 :style :calm} (s/default-settings :tunable)))
    (is (= {:reserve 1000 :style :calm} (s/clean-settings :tunable {:reserve 9999 :style :nope :junk 1})))
    (is (= {:reserve 400 :style :calm} ((s/decide-fn :tunable {:reserve 400}))))))

;; table_test
(deftest starting-table
  (let [t (t/starting-table)]
    (is (= [:shark :steady :cautious :impulsive] (map :strategy t)))
    (is (= [0 1 2 3] (map :color t)))
    (is (apply distinct? (map :name t)))
    (is (apply distinct? (map :id t)))))

(deftest names-stay-unique
  (dotimes [_ 200]
    (let [six (t/add-player (t/add-player (t/starting-table)))]
      (is (= 6 (count six) (count (set (map :name six)))))
      (is (= six (t/add-player six))))))

(deftest renaming
  (let [t (t/starting-table) [a b] t]
    (is (= "Enter a name" (t/name-error t (:id a) "  ")))
    (is (= "That name is taken" (t/name-error t (:id a) (str/upper-case (:name b)))))
    (is (= "Use 14 characters or fewer" (t/name-error t (:id a) "Bartholomew-the-3rd")))
    (is (= t (t/rename t (:id a) (:name b))))
    (is (= "Zed" (:name (first (t/rename t (:id a) " Zed ")))))))

(deftest order-and-color
  (let [t (t/starting-table) [a b c d] t]
    (is (= [b a c d] (t/move t (:id a) 1)))
    (is (= t (t/move t (:id a) -1) (t/move t (:id d) 1)))
    (is (= (:color b) (:color (last (t/add-player (t/remove-player t (:id b)))))))
    (is (= 2 (count (reduce t/remove-player t (map :id t)))))))

(deftest restoring-saved-tables
  (let [t (t/starting-table)]
    (is (= t (t/restore t)))
    (is (= :steady (:strategy (first (t/restore (assoc-in t [0 :strategy] :retired))))))
    (doseq [junk [nil 7 [] [{}] "x" (vec (take 1 t)) (assoc-in t [0 :name] (:name (second t)))]]
      (is (<= 2 (count (t/restore junk)) 6))
      (is (every? :name (t/restore junk))))))
```

Also test that a table saved with two players sharing an id, or with colors missing or repeated, comes back valid, and that settings of the wrong type fall back to their defaults.

- [ ] **Step 3: Run `npm test`.** Expected: fails, the namespaces don't exist.

- [ ] **Step 4: Implement the three namespaces.** `storage` looks up `js/localStorage` inside the `try` each time: it doesn't exist in Node, and some browsers throw when it's read. `table` keeps at least 40 short, common first names. A new color is the lowest one not in use. New players get `default-id`. Changing strategy resets settings to its defaults. `restore` returns a new starting table when the data isn't a valid table, and swaps only the strategy (and settings) when that alone is unknown.

- [ ] **Step 5: Run `npm test`.** Expected: 0 failures, 0 errors.

- [ ] **Step 6: Commit** `Add strategies and named players`

---

### Task 2: Play games and summarize them

**Files:**
- Create: `game/play.cljs`, `game/results.cljs`, `labels.cljs`, with tests
- Modify: `player_eval.cljs`, with a new test

**Interfaces:**
- Consumes: `strategies/decide-fn`, player maps
- Produces, `play`: `max-steps` (1500), `(spec player custom-fn) -> engine player spec`, `(play-game players seed custom-fn) -> compact result`
- Produces, `results`: `(player-results players results) -> [{:player :wins :rate}]` sorted by wins; `(headline players results) -> string`; `(turn-order results) -> [{:position :wins :rate}]`; `(stats results duration-ms)` (the engine's `calculate-statistics`); `(report stats results players) -> [{:title :rows [[label value]]}]`
- Produces, `labels`: `(property-label kw)`, `(square-label cell-index)`, `(fix-names text)`
- Produces, `player-eval`: `(compile-player code) -> {:decide f}` or `{:error {:message string :line int-or-nil}}`

- [ ] **Step 1: Write the failing tests**

```clojure
;; play_test, with p = 4 players from the starting table, two of them set to :shark
(deftest results-belong-to-players
  (let [r (play/play-game p 42 nil)]
    (is (= (set (map :id p)) (set (:seats r))))
    (is (contains? (set (map :id p)) (:winner r)))
    (is (= r (play/play-game p 42 nil)))
    (is (not-any? #(re-find #"transactions$" (name %)) (keys r)))   ; :has-auctions must stay
    (is (= r (edn/read-string (pr-str r))))
    (is (< (count (pr-str r)) 3000))))

(deftest seats-are-shuffled
  (with-redefs [play/max-steps 1]   ; whole games would take most of a minute
    (let [firsts (frequencies (map #(first (:seats (play/play-game p % nil))) (range 40)))]
      (is (= 4 (count firsts))))))

(deftest reported-seed-replays-the-game
  (let [r       (play/play-game p 7 nil)
        by-id   (into {} (map (juxt :id identity)) p)
        again   (core/rand-game-end-state (mapv #(play/spec (by-id %) nil) (:seats r)) 1500 {:seed (:seed r)})]
    (is (= (:transaction-count r) (count (:transactions again))))))

(deftest a-throwing-player-is-reported
  (let [r (play/play-game (assoc-in p [0 :strategy] :custom) 1 (fn [& _] (throw (js/Error. "boom"))))]
    (is (nil? (:winner r)))
    (is (= "boom" (:exception-message r)))))

;; results_test, with hand-written results: Leo wins 3, Maya 1, one without a winner
(deftest per-player
  (is (= [["Leo" 3 60.0] ["Maya" 1 20.0]] (map (juxt (comp :name :player) :wins :rate) (r/player-results ps rs))))
  (is (= "Leo won 60% of the games" (r/headline ps rs)))
  (is (= "Leo and Maya are tied on 50%" (r/headline ps tied)))
  (is (= "No game finished with a winner" (r/headline ps none))))

;; labels_test
(is (= "Park Place" (l/property-label :park-place)))
(is (= "B&O Railroad" (l/property-label :b&o-railroad)))
(is (= "St. Charles Place" (l/property-label :st-charles-place)))
(is (= "Leo purchases New York Ave for $200" (l/fix-names "Leo purchases new york ave for $200")))

;; player_eval_test
(is (fn? (:decide (pe/compile-player templates/steady-player-template))))
(is (= 4 (get-in (pe/compile-player "(ns me)\n\n(def x 1)\n(defn decide [a b c d] (nope))") [:error :line])))
(is (= "Your code needs a function called decide." (get-in (pe/compile-player "(def x 1)") [:error :message])))
```

Also test that:
- `report` covers every value `print-simulation-results` shows: performance, games without a winner, exceptions, seeds of games that failed or hit the limit, game length, auctions, building shortages, unfinished games
- By strategy has one row per strategy, and calls `:custom` "Your player"
- Lab code calling `rand`, `rand-int`, `rand-nth` or `shuffle` plays the same game twice from the same seed
- Lab code that throws a string or a plain object, not an error, still gives a readable message

- [ ] **Step 2: Run `npm test`.** Expected: the new tests fail.

- [ ] **Step 3: Implement.** `play-game` binds `rng/*rng*` to `(rng/make seed)`, shuffles players with `rng/shuffle`, then calls `core/rand-game-end-state` with 1500, as `run-simulation` does. The winner's position is the index of `:winner-id` in the final state's `:players`. Rates are shares of all games played. Drop every `...-transactions` list and the two raw auction lists from the analysis. Replace what `strip-ns-form` removes with the same number of blank lines, so SCI's own line numbers are right. For a missing bracket, use the row in `:edamame/opened-delimiter-loc`. When `ex-message` is nil, describe `ex-cause`. Bind `rng/*rng*` to a fixed seed while compiling, so a top-level `(def x (rand))` is the same in every worker. Keep `create-player-fn` and `run-custom-game` until Task 8; the old Lab uses them. A `decide` that throws during a game rethrows with "(line N)" added when SCI gives a line. In `player_eval.cljs`, bind `rand`, `rand-int`, `rand-nth` and `shuffle` in the Lab's evaluator to the `jmshelby.monopoly.rng` versions (`:namespaces` `'clojure.core`). `report` returns nothing for no results, and reads `:sample-auctions` from the results, since the statistics don't include them. `report` sections, in order: By strategy, Does going first help?, Game length, Auctions, Building shortages, Unfinished games, Errors and seeds, Speed. Leave out sections with nothing to show, and use player names, never seat letters.

- [ ] **Step 4: Run `npm test`.** Expected: 0 failures.

- [ ] **Step 5: Commit** `Play and summarize games per player`

---

### Task 3: Record a game for Watch

**Files:**
- Create: `game/recording.cljs`, `game/log.cljs`, with a test for each

**Interfaces:**
- Consumes: `play/spec`, `play/max-steps`, `labels/fix-names`, `labels/property-label`
- Produces, `recording`: `(record players seed) -> recording`, `(landings moves tx) -> [40 ints]`, `(frame-at-tx frames tx) -> index` of the first frame whose `:tx` is at least `tx`
- Produces, `log`: `(entries state players monopolies) -> [{:tx :text :moment}]`, where `state` is the engine's final game state and `monopolies` is `[{:tx int :player "id" :group kw}]`

- [ ] **Step 1: Write the failing tests.** `ps` is four players in the order Shark, Shark, Steady, Impulsive. `won` is seed 6, checked in ClojureScript: it has a winner, bankruptcies, rents of $300 or more, and monopolies completed by a trade and by a bankruptcy. Record the 20 seeds once and share them between the tests that need them.

```clojure
;; recording_test
(deftest a-finished-game
  (let [r (rec/record ps won) end (last (:frames r))]
    (is (= :won (get-in r [:outcome :status])))
    (is (= 1 (count (filter pos? (:worth end)))))
    (is (= (get-in r [:outcome :winner])
           (:id (nth ps (first (keep-indexed (fn [i w] (when (pos? w) i)) (:worth end)))))))
    (is (= (map :id ps) (map :id (:players r))))
    (is (apply < (map :tx (:frames r))))
    (is (= r (rec/record ps won)))
    (is (= r (edn/read-string (pr-str r))))))

(deftest same-game-as-the-engine
  (let [r     (rec/record ps won)
        again (core/rand-game-end-state (mapv #(play/spec % nil) ps) 1500 {:seed won})]
    (is (= (count (:transactions again)) (:tx (last (:frames r)))))))

(deftest log-lines-up-with-the-board
  (let [{:keys [log frames]} (rec/record ps won)]
    (is (= (:tx (last frames)) (:tx (last log))))
    (is (apply < (map :tx log)))
    (is (every? #(= (:frame %) (rec/frame-at-tx frames (:tx %))) log))
    (is (= #{nil :monopoly :bankruptcy :rent} (set (map :moment log))))))

(deftest every-new-monopoly-is-announced)
;; over 20 seeds: each time a player owns all of a color group they didn't own all of one step
;; earlier, a log entry in that step names the player and the group

(deftest landings-count-up-to-a-point
  (is (= [2 0 1] (take 3 (rec/landings [[1 0] [3 2] [5 0] [9 1]] 5))))
  (is (= 40 (count (rec/landings [] 0)))))

(deftest unfinished-games-say-why
  (with-redefs [play/max-steps 20]
    (is (= :limit (get-in (rec/record ps won) [:outcome :status]))))
  (with-redefs [strategies/decide-fn (fn [& _] (fn [& _] (throw (js/Error. "boom"))))]
    (is (= {:status :error :winner nil :message "boom"} (:outcome (rec/record ps won))))))

;; log_test
(deftest log-reads-like-sentences)
;; over 20 seeds, with player names that contain no single letters: no entry has "MONOPOLY FORMED", "!!!",
;; "*", "{", a colon followed by a letter, "[", or, outside a card's quoted text and after removing "B&O",
;; a lone letter A to F
;; small hand-written game states, one per case:
;; a repair card with 0 houses and 2 hotels reads "... pays $200 to the bank (card)"
;; acquiring a mortgaged property, lifting a mortgage, selling all buildings, and leaving jail on a
;;   double each read as a sentence with the player's name, never as data
;; each fixed entry in the list under Step 4 reads as given there
;; players named "boardwalk", "*Leo*", "B" and "$&" appear exactly as typed
```

- [ ] **Step 2: Run `npm test`.** Expected: the new tests fail.

- [ ] **Step 3: Implement `recording`.** Step `core/advance-board` from `core/init-game-state`, all with `rng/*rng*` bound to `(rng/make (rng/normalize seed))`, as `core/rand-game-end-state` does. Players keep table order; nothing is shuffled. Add a frame after each step that adds a `:roll` transaction, and one for the final state if anything happened since. There is always at least one frame: if the game stops before the first roll, it is the starting position with `:tx` 0. Frame n shows as "Turn n+1". Net worth is cash plus `util/player-property-sell-worth`. Cash and net worth are 0 once bankrupt; the engine leaves some behind (workaround for https://github.com/jmshelby/monopoly/issues/48). `:moves` comes from `:move` transactions' `:after-cell`.

  Work out new monopolies by comparing who owns each full street group before and after every step. Pin each to the step's last `:purchase`, accepted `:trade`, `:auction-completed` or `:bankruptcy` that gave that player a property of the group.

  `:numbers` comes from `analysis/summarize-game` on the final state and covers today's single-game screen: turns and log length; cash (of players still in) and properties in play; money to and from the bank, labelled "Taxes, cards and fees to the bank" and "From the bank", because the engine leaves purchases out; each player's status, cash, properties and net worth; bankruptcies; trades made and declined; houses built; rent paid; auctions started, sold and passed. Use player names, never seat letters.

- [ ] **Step 4: Implement `log`.** Before calling `analysis/print-transaction-log`, replace seat ids in the whole state with single private-use characters (`\uE000` and up) using `walk/postwalk-replace`. Capture the output, parse lines matching `[ n] text`, strip the `*` and `!!!` markers, fix the wording, and put the real names in last, with a replacement function rather than a replacement string, so nothing in a name is ever changed. An entry's `:tx` is the number before the next entry's, or the transaction count for the last one.

  The engine's log has three known problems. Keep the workarounds together, each with a comment linking its issue:
  - https://github.com/jmshelby/monopoly/issues/45: it misses many monopolies. Drop its "MONOPOLY FORMED" text and use `monopolies`.
  - https://github.com/jmshelby/monopoly/issues/46: a repair card for houses and hotels shows only the first payment. Add up the consecutive card payments the entry covers.
  - https://github.com/jmshelby/monopoly/issues/47: `:acquisition`, `:unmortgage-property`, `:liquidate-assets` and leaving jail on a double print raw data. Write their text from the transactions. Also from that issue:
    - A roll in jail that isn't a double: "Leo rolls 2 and 3 in jail, no double"
    - A move whose `:cause` is `[:roll :double 3]`: "Leo rolls a third double and goes to jail"
    - A purchase with `:building-type :hotel` builds a hotel, not a house
    - Card payments to and from the bank: "Leo pays $15 to the bank", "Leo collects $50 from the bank"
    - Chance, Community Chest and color groups get proper names, like properties

  Moments are monopolies, bankruptcies and rents of $300 or more. Wording:
  - Purchase: "Nina buys Baltic Ave for $60 and completes the brown group"
  - Trade: "Leo completes the orange group in a trade with Omar", or both players when both do
  - Auction: "Leo wins Boardwalk for $300 at auction and completes the blue group"
  - Bankruptcy, still a `:bankruptcy` moment: "Omar goes bankrupt to Leo, who completes the red and green groups"

- [ ] **Step 5: Run `npm test`.** Expected: 0 failures.

- [ ] **Step 6: Commit** `Record games to watch`

---

### Task 4: Background worker and runner

**Files:**
- Create: `worker.cljs`, `runner.cljs`, `version.cljs`, with a runner test
- Modify: `shadow-cljs.edn`, `package.json`, `.gitignore`, `.github/workflows/pr-build.yml`

**Interfaces:**
- Consumes: `play/play-game`, `recording/record`, `player-eval/compile-player`
- Produces: `(runner/start! {:job :on-results :on-end}) -> stop!`, where
  - `on-results` gets a vector of new compact results, or of one recording
  - `on-end` gets `{:status :done|:stopped|:failed :message string-or-nil :line int-or-nil}`, exactly once
  - optional for tests: `:prepare`, `:spawn`, `:batch-size` (50), `:tick-ms` (1000), `:max-ticks` (30), `:flush-ms` (250)
- Produces: `(runner/prepare!) -> promise`, which downloads the worker's script once and keeps it. Called when Showdown, Watch or the Lab opens, and by `start!`. A failed download isn't kept, so the next call tries again.
- Messages are EDN strings. To the worker: one job, its `:seeds` holding only this batch. From it: `{:type :ready :version string}`, `{:type :result :value v}`, `{:type :finished}`, `{:type :error :message :line}`.

`:spawn` is `(fn [on-message on-error] {:post! f :terminate! f})`. The default makes a real `js/Worker` from a Blob URL of the downloaded script. Keep one Blob URL for the life of the page and never revoke it. In development (`goog.DEBUG`) the default `:spawn` uses the script's address instead, so it picks up recompiled code. `prepare!` always downloads, in development too, because tests run with `goog.DEBUG` on.

- [ ] **Step 1: Write the failing tests** with a fake `:spawn` that records live workers and lets the test send replies

```clojure
(deftest replaces-the-worker-every-50-games)
;; 120 seeds: batches of 50, 50, 20; 3 spawned; never 2 alive; 120 results in order;
;; on-end once with {:status :done}; 0 alive afterwards
(deftest stop-keeps-results)
;; 3 results then stop!: they are flushed before on-end {:status :stopped}; 0 alive;
;; later messages from that worker are ignored; a second stop! does nothing
(deftest stop-while-starting)
;; stop! before :prepare resolves: nothing is ever spawned, on-end once with {:status :stopped}
;; stop! after spawning but before :ready: the worker is terminated, on-end once with {:status :stopped}
(deftest failures-end-the-run)
;; {:type :error :message "bad" :line 4} -> {:status :failed :message "bad" :line 4}, earlier results kept
;; worker load error -> {:status :failed :message "Couldn't run the games. Reload the page and try again."}
;; :prepare fails -> {:status :failed :message "Couldn't load the games. Check your connection and try again."}
;; :ready with another version -> {:status :failed :message "The site was updated. Reload the page and try again."}
(deftest the-script-is-downloaded-once)
;; with a fake fetch: two runs and three workers, one download; a failed download is tried again next time;
;; a 200 reply that is HTML, which is what the host sends for a missing file, counts as a failure
(deftest a-stuck-game-times-out)
;; :ready then silence for :max-ticks ticks -> {:status :failed
;;   :message "A game ran longer than 30 seconds, so the run was stopped."}
(deftest sleeping-is-not-a-timeout)
;; the clock jumps an hour between two ticks -> the run continues
(deftest results-are-batched)
;; 10 replies within one :flush-ms -> on-results called once with 10
```

- [ ] **Step 2: Run `npm test`.** Expected: the new tests fail.

- [ ] **Step 3: Implement the runner.** Count ticks since the last message, not elapsed time: a sleeping phone pauses the worker and the ticks together. Start counting at `:ready`. End each worker before spawning the next.

- [ ] **Step 4: Implement the worker and its build.** Add a second shadow-cljs build, `:worker`: one module with `:web-worker true`, `:output-dir "resources/public/js/worker"`, `:asset-path "/js/worker"`, no preloads and `:devtools {:enabled false}`. Its release output must be one file that runs from a Blob URL. `index.html` still loads only `app.js`. The `release` and `watch` scripts and the pull request check build both `app` and `worker`, and `.gitignore` lists the new folder.

  `version.cljs` is `(goog-define id "dev")`. Both builds set it with `:closure-defines {jmshelby.monopoly-web.version/id #shadow/env ["SITE_VERSION" "dev"]}`, and `release` is `SITE_VERSION=$(date +%s) shadow-cljs release app worker`. The worker sends it with `:ready`.

  Compile Lab code once per job, and post its error if there is one.

- [ ] **Step 5: Check.** Run `npm test` (0 failures) and `npm run release` (no warnings). `worker.js` must contain SCI. `app.js` still has it until Task 8, because the old Lab uses it. Nothing on the page starts a run until Task 6, so test the real worker in a copy of the site outside the repository: call `runner/start!` from `core/init` in a release build, and check in a real browser that a run of more than 50 games finishes after the network is switched off partway. The old site still works.

- [ ] **Step 6: Commit** `Run games in one background worker`

---

### Task 5: New look, navigation and home

**Files:**
- Create: `resources/public/css/site.css`, `resources/public/css/old.css`, `resources/public/fonts/`, `views/shell.cljs`, `views/parts.cljs`, `views/board.cljs`, `views/home.cljs`, `sample.cljs`, `e2e/server.js`, `e2e/site.spec.js`, `playwright.config.js`
- Modify: `index.html`, `routes.cljs`, `core.cljs`, `firebase.json`, `package.json`, `package-lock.json`, `.gitignore`, `pr-build.yml`

**Interfaces:**
- Consumes: `strategies/entries`, `results/player-results`, `labels/square-label`
- Produces, `parts`: `[seat-dot color]`, `[win-bars rows fair-rate]` (rows from `player-results`), `[section title body]` (expandable), `[tabs {:selected :on-select :items [[key label]]}]`
- Produces, `board`: `[board {:frame :players :heat}]`; `:heat` is nil or 40 counts, `:frame` may be nil
- Produces, `routes`: `:home "/"`, `:showdown "/showdown"`, `:watch "/watch"`, `:lab "/lab"`. `/setup` and `/bulk-sim` open Showdown, `/single-game` opens Watch, `/player-lab` opens the Lab, and anything else opens home. Until Tasks 6 to 8 replace them, `/showdown` shows the old setup screen with the game mode set to `:bulk`, `/watch` shows it with `:single`, and `/lab` shows the old Lab; `/bulk-sim` and `/single-game` keep showing the old run screens. The `:navigate` effect also accepts the old names: `:battle-opoly` goes home, `:player-lab` to the Lab, and `:setup` to Showdown or Watch by game mode.

- [ ] **Step 1: Set up browser tests.** Add `@playwright/test` pinned to `1.63.0` and `"e2e": "playwright test"`. Two Chromium projects, `phone` (390x844, touch, `isMobile: true`) and `desktop` (1440x900), and a WebKit `iphone` project that is only defined when `process.env.CI` is set. `e2e/server.js` serves `resources/public` and falls back to `index.html`, like the host. Set `timeout: 300000`, since runs take longer than the default 30 seconds. `.gitignore` gets `/test-results/` and `/playwright-report/`. In `pr-build.yml`, run `npm run release`, `npx playwright install --with-deps chromium webkit`, then the tests. Don't run `playwright install` in this environment; Chromium is already there.

- [ ] **Step 2: Write the failing tests**

```js
// main may be what scrolls, not the page
const noSideScroll = async p => expect(await p.evaluate(() =>
  ['html', 'body', '#app', 'main'].map(s => document.querySelector(s))
    .filter(e => e && e.scrollWidth > e.clientWidth).map(e => e.tagName))).toEqual([])

test('home explains the site and leads to a showdown', async ({page}) => {
  await page.goto('/')
  await expect(page.getByRole('heading', {level: 1})).toHaveText('Which Monopoly strategy wins the most?')
  await expect(page.getByText('Leo won 40% of 500 games')).toBeVisible()
  await expect(page.getByRole('heading', {name: 'The strategies'})).toBeVisible()
  await noSideScroll(page)
  await page.getByRole('link', {name: 'Start a showdown'}).click()
  await expect(page).toHaveURL(/\/showdown$/)
})
// old links: each of /setup /bulk-sim /single-game /player-lab marks the right navigation item
// as current; /nope shows home. Old screens still render and work inside the new shell until Tasks 6 to 8.
// the old setup screens at /showdown and /watch each lead to a finished run
// navigation items are links: they have an href, and the back button returns to the previous screen
// every request the home page makes goes to the site itself
// at 360px wide, no sideways scrolling, and every button is at least 44px tall
```

- [ ] **Step 3: Run `npm run e2e -- --trace off`.** Expected: fails on the heading.

- [ ] **Step 4: Implement.** Port the mockup's CSS to `site.css`, dropping its `#mock` and `.phone` rules and turning its container queries into width queries. Remove Bootstrap from `index.html`. Self-host Jost 600 and Inter 400, 500 and 600 (latin woff2, from the `@fontsource` packages) with their licenses. Copy the `<style>` block in `index.html` and the rules `styles.cljs` generates into `old.css`, with every rule limited to `.old`, the wrapper around old screens, and stop requiring `styles.cljs` from `core.cljs`: as it is, it changes the whole page as soon as it loads. Remove all three stylesheet links from `index.html`. Home's "Watch a game" is a link to `/watch` for now. Respect `prefers-reduced-motion`.

  `sample.cljs` holds the real 500-game run (Leo, Shark, 200 wins; Maya, Shark, 182; Nina, Steady, 89; Omar, Impulsive, 27; 2 without a winner) and one mid-game frame with several monopolies and some hotels, from a game recorded with Task 3's code in ClojureScript. In `firebase.json`, send `Cache-Control: no-cache` for `**`, since every address serves the page, so files from different deploys never mix.

- [ ] **Step 5: Run `npm test` and the browser tests.** Expected: all pass. Compare screenshots at both sizes with the mockup.

- [ ] **Step 6: Commit** `Add the new look, navigation and home page`

---

### Task 6: Showdown

**Files:**
- Create: `views/setup.cljs`, `views/showdown.cljs`, `effects.cljs`, `test/.../events_test.cljs`
- Modify: `core.cljs`, `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `e2e/site.spec.js`

**Interfaces:**
- Consumes: `table`, `runner/start!`, `results`, `parts/win-bars`
- Produces, state: `:table [player]`, `:name-drafts {id text}` for names that can't be used yet, and `:showdown {:games 100 :status :idle|:running|:done|:stopped|:failed :players :results :stats :total :message :started-at}`, where `:players` is copied from the table when the run starts
- Produces, events: `::start-showdown`, `::stop-run`, `::run-results run-id results`, `::run-ended run-id end`, and one `::table-...` event per `table` function, each of which saves the table
- Produces, effects, in `effects.cljs`: `:run/start {:run-id :job}`, `:run/stop`, `:run/prepare`, `:storage/write`, and `:navigate` moved from `routes.cljs`. One run exists at a time, kept as `:run {:id :owner}` where `:owner` is `:showdown`, `:watch` or `:lab`.
- Produces, view: `[setup/player-cards {:ordered? bool}]`, reused by Watch

- [ ] **Step 1: Write the failing event tests** (effects stubbed)

```clojure
(deftest stale-results-are-ignored)       ; ::run-results with an old run-id leaves the db unchanged
(deftest results-keep-their-own-players)  ; rename and change strategy mid-run: [:showdown :players] is unchanged
(deftest starting-another-run-stops-the-first)
;; a running showdown with 5 results, then a run owned by :watch starts:
;; showdown is {:status :stopped}, still has 5 results,
;; :message "Stopped after 5 games because another run started."
(deftest table-survives-a-reload)         ; the saved table is restored in order at start-up
(deftest unusable-names-wait)
;; typing "" or a taken name keeps the text as a draft with its message, leaves the table alone and blocks
;; the run; a usable name clears the draft and is saved; removing the player clears it too;
;; when another change frees a taken name, the draft waiting for it is used
```

- [ ] **Step 2: Write the failing browser tests**
  - 25 games: Run, wait for the end, headline matches `/won \d+% of the games|tied on/`, one bar per player, every section opens
  - 750 games: the warning shows; Stop within 3 seconds of the first result keeps the results and reads "Stopped after N games"
  - Two players on one strategy show as two rows, and "is mostly luck" appears
  - A taken name stays in the box with "That name is taken" and Run is disabled
  - 100 games, desktop only, as one test: the network is switched off after the first result and all 100 finish, and the longest gap between animation frames stays under 200ms (the gap isn't checked when `process.env.CI` is set)
  - Give the expectation that waits for a run to end its own long timeout: 25 games take up to half a minute here, 100 up to two minutes

- [ ] **Step 3: Run both suites.** Expected: the new tests fail.

- [ ] **Step 4: Implement.** Setup copy: "Seats and first turn are random every game, so nobody gets a lasting edge." Build setting controls from `strategies/entry`: a number input, a select or a switch. Seeds come from `rng/new-seed`. Recompute statistics once per `on-results`. Results have "Run it again", "Change players" and "Watch one game", which first sets the table to the players from the run. `core.cljs` requires `effects.cljs`, reads the saved table with `storage/read-edn` and passes it in: `(rf/dispatch-sync [::events/initialize-db saved])`. The event runs it through `table/restore`. Old events the remaining old screens need stay until Tasks 7 and 8. Route `:showdown` to the new screen.

- [ ] **Step 5: Run both suites.** Expected: all pass. Compare with the mockup at both sizes.

- [ ] **Step 6: Commit** `Add Showdown with results per player`

---

### Task 7: Watch

**Files:**
- Create: `views/chart.cljs`, `views/watch.cljs`
- Modify: `views/board.cljs`, `views/home.cljs`, `effects.cljs`, `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `e2e/site.spec.js`, `events_test.cljs`

**Interfaces:**
- Consumes: `setup/player-cards {:ordered? true}`, `board`, `recording/landings`, the run effects
- Produces, state: `:watch {:status :idle|:loading|:ready|:failed :data :frame 0 :playing? :fast? :heat? :tab :moments|:log|:numbers :message}`
- Produces, events: `::watch-game` (a new game with a new seed), `::replay` (the recorded game from its first frame, playing), `::tick`, `::seek frame`, `::toggle-play`
- Produces: `[chart/net-worth {:frames :players :frame}]`

- [ ] **Step 1: Write the failing event tests:** `::tick` advances one frame and stops playing at the last; `::seek` clamps to the frames available; changing to another screen pauses; `::replay` keeps `:data` identical, sets `:frame` to 0, plays, and starts no run; `::watch-game` starts a run with a different seed and the same players.

- [ ] **Step 2: Write the failing browser tests**
  - Move the second player up, watch the game, and the log's first roll is by that player
  - Setup has no button matching `/shuffle order|random/i`, and the first card reads "Goes first"
  - Play, pause, drag the slider, skip to the end: the board, standings, chart and log follow
  - No log entry later than the current turn is in the page, and the winner isn't named before the last turn. Before the end, Numbers reads "The numbers fill in when the game ends."
  - The heat map switch shows counts that change with the slider; it is off by default
  - At the end, Replay shows turn 1 again and ends with the same winner and the same last log entry, with the network switched off
  - Replay isn't in the page before the game ends
  - "New game, same players" plays a different game with the same order
  - Home's "Watch a game" goes straight to a game with the saved table

- [ ] **Step 3: Run both suites.** Expected: the new tests fail.

- [ ] **Step 4: Implement.** Setup copy: "The top player goes first. Use the arrows to change the order." One column of cards at every width. After a move, focus stays on the same player's arrow. Normal speed is 3 turns a second and Fast is 12. A `:playback/start` and `:playback/stop` effect in `effects.cljs` owns the timer that dispatches `::tick`. Home's "Watch a game" opens `/watch` and dispatches `::watch-game`. Heat colors are the mockup's five-step ramp from `rgb(207,232,213)` to `rgb(150,28,72)`, on a square root scale, with counts on the squares, ownership markers hidden and a key in the middle. The buttons at the end are Replay, "New game, same players" and "Change players". `:limit` reads "This game reached the turn limit without a winner." and `:error` reads "This game stopped because of an error:" followed by the message.

- [ ] **Step 5: Run both suites.** Expected: all pass. Compare with the mockup at both sizes, with the heat map on and off.

- [ ] **Step 6: Commit** `Add Watch with a heat map`

---

### Task 8: Lab, and removing the old site

**Files:**
- Create: `views/lab.cljs`
- Modify: `player_templates.cljs`, `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `core.cljs`, `deps.edn`, `package.json`, `shadow-cljs.edn`, `README.md`, tests
- Delete: everything listed as removed under Files

**Interfaces:**
- Consumes: `table`, `runner`, `results`, `parts`
- Produces, state: `:lab {:code :opponents [player] :games "100" ...}` plus the same run keys as `:showdown`; `(events/parse-games s) -> int or nil`

- [ ] **Step 1: Write the failing tests**

```clojure
(is (= [1 750 100] (map e/parse-games ["1" "750" " 100 "])))
(is (every? nil? (map e/parse-games ["" "0" "751" "2.5" "abc" "-3"])))
(is (not (str/includes? templates/steady-player-template "\\\"")))
```

Browser tests:
  - The starter player runs 5 games; results show wins, the expected share and how it compares
  - Clearing the games box shows "Enter a number from 1 to 750" and disables Run
  - A missing bracket shows the message and its line. `(throw (js/Error. "boom"))` inside `decide` shows "boom"
  - `(defn decide [a b c d] (loop [] (recur)))`: the page stays usable, and Stop ends the run
  - Edited code survives a reload. "Reset to the starter player" asks first, then restores it
  - On a phone: Code, Opponents and Results tabs, Run always visible, and Run switches to Results. After typing, switching tabs and back, undo still works
  - The line about code starting fresh every 50 games is on the page

- [ ] **Step 2: Run both suites.** Expected: the new tests fail.

- [ ] **Step 3: Implement.** Your player is `{:id "you" :name "You" :strategy :custom}`, with three named opponents whose names and strategies can be changed. Say that your player gets a random seat each game. Keep the comparison thresholds from `views_simple.cljs` (1.2, 1.0, 0.8). Keep all of today's editor features. Results also show every section of `results/report`, as Showdown does; today's Lab shows the whole report. Save code as it changes, at most once a second, and when leaving the screen. Switching tabs hides the editor instead of removing it. Near the editor: "Your code starts fresh every 50 games, so it can't remember anything for longer than that."

- [ ] **Step 4: Remove the old site** and its dependencies. `grep -rE "re-com|spade|garden|views-simple|core.async|core.memoize" src deps.edn shadow-cljs.edn resources/public/index.html` finds nothing. The engine brings its own core.async and core.memoize. `app.js` no longer contains SCI: compare with `npm run build-report`.

  Update `README.md`: how to run and test the site, how to add a strategy, why the worker is replaced every 50 games, and a known limitation (Lab code can't remember anything for longer than 50 games, and why). Replace its old screenshot.

- [ ] **Step 5: Run everything.** `npm test`, `npm run release` and the browser tests all pass. `git diff --check` is clean.

- [ ] **Step 6: Commit** `Rebuild the Lab and remove the old site`

---

### Task 9: Final checks

**Files:**
- Create: `e2e/soak.js`

- [ ] **Step 1: Write `e2e/soak.js`.** It plays two 750-game Showdowns in a row in one tab, on the release build in desktop Chrome, logs the tab's memory every 50 games, and fails if it passes 1.5GB, the tab crashes, or fewer than 750 games finish either time.
- [ ] **Step 2: Run it** on its own. Expected: 750 games twice, under 1.5GB throughout. It takes about half an hour, so run it in the background; it isn't part of CI. Also run 100 games with four Railroad Barons and two Cautious, the heaviest table found, and record its peak memory.
- [ ] **Step 3: Go through every screen** at 360, 390, 768 and 1440px on the release build, by keyboard as well, against the mockup and the spec's "Other bugs to fix" list. Fix what differs.
- [ ] **Step 4: Check the pull request's preview site** loads, and that every address is sent with `no-cache`.
- [ ] **Step 5: Commit** `Add a long-run memory check` and update the pull request description.

---

### Task 10: Remove the planning documents

- [ ] **Step 1: Check `README.md`** covers everything worth keeping: running and testing, adding a strategy, why the worker is replaced every 50 games, and the known limitation.
- [ ] **Step 2: Delete `docs/superpowers/`.** `git diff --name-only origin/main` lists nothing under `docs/`, and searching the repository for `superpowers` finds nothing.
- [ ] **Step 3: Commit** `Remove planning documents`
- [ ] **Step 4: Rewrite the pull request's title and description** to describe the finished site, with no links to these documents.
