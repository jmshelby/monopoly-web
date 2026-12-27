# Site Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the site with a modern, phone-friendly one built around Showdown (many games), Replay (one game) and the Lab, with games running off the page's thread.

**Architecture:** Pure namespaces hold players, strategies, game playing and results, and are tested in Node. A runner on the page owns one background worker at a time, replaces it every 50 games, and hands results to re-frame. New screens replace the old ones one route at a time, so the site works after every task.

**Tech Stack:** ClojureScript, shadow-cljs, reagent, re-frame, bidi/pushy, SCI, CodeMirror, plain CSS, `cljs.test` on Node, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-27-site-redesign-design.md`. The approved look is `docs/superpowers/specs/2026-12-27-site-redesign-mockup.html` ("the mockup"). Take layout, colors, sizes and copy from it. Where they differ, the spec wins.

## Global Constraints

- No change to the core `monopoly` library or its pinned sha.
- One background worker alive at a time, replaced every 50 games.
- Games per run: 25, 50, 100, 250, 500, 750; default 100. Lab: any whole number from 1 to 750, default 100.
- At 500 games or more, show "Big runs can take several minutes, especially on a phone."
- Games stop at 1,500 steps. A game running longer than 30 seconds is stopped with a message.
- 2 to 6 players. Names are unique within a table, at most 14 characters.
- Names in the interface: Showdown, Replay, Lab, strategies. Never "Play", "Simulate" or "profile".
- No screen names a strategy, except through the starting table and the stored sample.
- Works from 360px wide with no sideways scrolling. Touch targets at least 44px, inputs 16px.
- Randomness that affects a game goes through `jmshelby.monopoly.rng`.
- Fonts and styles are served from the site. No chart library.
- No trailing whitespace (`git diff --check`).

## Review Focus

1. A phone sleeps or the tab is hidden mid-run: the run carries on afterwards and isn't reported as a 30-second timeout. (Task 4)
2. A visitor starts a Replay while a Showdown is running: the Showdown stops, keeps its results and says so. (Task 6)
3. A returning visitor has saved data that is corrupt, or names a strategy that no longer exists: the page loads with a valid table. (Task 1)
4. A returning visitor's browser has an old copy of one script after a deploy: scripts always match each other. (Task 5)
5. A visitor edits the table while its Showdown is running or finished: results keep the names and strategies they were played with. (Task 6)

## Files

All under `src/jmshelby/monopoly_web/`, with tests mirrored in `test/jmshelby/monopoly_web/`.

| File | Responsibility |
|---|---|
| `strategies.cljs` | The only source of strategies and their settings |
| `table.cljs` | Players: names, colors, order, saving and restoring |
| `labels.cljs` | Readable names for squares and properties |
| `game/play.cljs` | Play one game for a Showdown or Lab run, compact result |
| `game/replay.cljs` | Record one game: frames, landings, log, big moments |
| `game/results.cljs` | Per-player, by-strategy and turn-order results, report sections |
| `player_eval.cljs` | Existing Lab evaluator, changed to return errors |
| `worker.cljs` | Worker entry point: receives a job, posts replies |
| `runner.cljs` | Page side: starts, replaces and stops workers |
| `storage.cljs` | Safe localStorage reads and writes |
| `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `core.cljs` | Rewritten around the new state |
| `views/` `shell`, `parts`, `home`, `setup`, `showdown`, `board`, `chart`, `replay`, `lab` | One file per screen, plus shared parts |
| `sample.cljs` | Stored sample result and board still for the home page |
| `resources/public/css/site.css`, `resources/public/fonts/` | All styles; Jost and Inter |
| `e2e/` | Playwright tests and a small static server |

Removed by the end: `views.cljs`, `views_simple.cljs`, `styles.cljs`, `resources/player-templates/`, `resources/public/vendor/`, `karma.conf.js`, and the re-com, garden and spade dependencies.

## Shared data shapes

```clojure
;; Player. :strategy is an entry id, or :custom for the Lab's own player
{:id "uuid" :name "Leo" :color 1 :strategy :shark :settings {}}   ; :color 0-5

;; Job, from the page to the runner
{:kind :games  :players [player] :seeds [int] :code nil}  ; :code only for the Lab
{:kind :replay :players [player] :seed int}

;; Compact result of one game
{:seed int                 ; replays this game with players in :seats order
 :seats ["id" ...]         ; player ids in playing order
 :winner "id"              ; nil without a winner
 :sample-auctions [{:property kw :winner "id" :winning-bid int}]  ; at most 3
 ...}                      ; analyze-game-outcome's other keys, minus its transaction lists

;; Replay
{:seed int :players [player]
 :frames [{:tx int :cells [int] :worth [int] :cash [int]     ; vectors in player order
           :owners {:boardwalk {:player 0 :houses 5}}}]       ; 5 houses is a hotel
 :moves [[tx cell] ...]
 :log [{:tx int :frame int :text "..." :moment nil}]          ; :monopoly, :bankruptcy or :rent
 :numbers {:auctions int :trades int :houses-built int :rent-paid int}
 :outcome {:status :won :winner "id" :message nil}}           ; or :limit, :error
```

---

### Task 1: Strategies and players

**Files:**
- Create: `strategies.cljs`, `table.cljs`, `storage.cljs`, and tests for the first two
- Modify: `shadow-cljs.edn`, `package.json`, `.github/workflows/pr-build.yml`, `.gitignore`

**Interfaces:**
- Produces, `strategies`: `(entries)`, `(entry id)`, `(default-settings id)`, `(clean-settings id settings)`, `(decide-fn id settings)`, `default-id`, and `*site-entries*` (dynamic, default `[]`, for strategies defined on the site)
- Produces, `table`: `(starting-table)`, `(new-player table)`, `(add-player table)`, `(remove-player table id)`, `(name-error table id name) -> string or nil`, `(rename table id name)`, `(set-strategy table id strategy)`, `(set-setting table id k v)`, `(move table id delta)`, `(shuffle-strategies table)`, `(restore data) -> table`
- Produces, `storage`: `(read-edn key) -> data or nil`, `(write-edn! key data)`; neither ever throws

An entry is `{:id :label :description :difficulty}` plus either `:decide`, or `:settings` and `:make-decide` (a function from settings to a decide function). A setting is `{:key :label :kind :default}`, where `:kind` is `:number` (with `:min :max :step`), `:choice` (with `:options [[value label]]`) or `:toggle`.

- [ ] **Step 1: Add the test build.** In `shadow-cljs.edn` add `:test {:target :node-test :output-to "target/test.js"}`. In `package.json` add `"test": "shadow-cljs compile test && node target/test.js"`. Run `npm test` in `pr-build.yml` before the build step.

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

- [ ] **Step 3: Run `npm test`.** Expected: fails, the namespaces don't exist.

- [ ] **Step 4: Implement the three namespaces.** `table` keeps at least 40 short, common first names. A new color is the lowest one not in use. New players get `default-id`. Changing strategy resets settings to its defaults. `restore` returns a new starting table when the data isn't a valid table, and swaps only the strategy (and settings) when that alone is unknown.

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
    (is (contains? (set (map :id p)) (:winner r)))   ; if seed 42 has no winner, pick one that does
    (is (= r (play/play-game p 42 nil)))
    (is (not-any? #(re-find #"transactions$|auctions$" (name %)) (keys (dissoc r :sample-auctions))))
    (is (< (count (pr-str r)) 3000))))

(deftest seats-are-shuffled
  (let [firsts (frequencies (map #(first (:seats (play/play-game p % nil))) (range 40)))]
    (is (= 4 (count firsts)))))

(deftest reported-seed-replays-the-game
  (let [r       (play/play-game p 7 nil)
        by-id   (into {} (map (juxt :id identity)) p)
        replay  (core/rand-game-end-state (mapv #(play/spec (by-id %) nil) (:seats r)) 1500 {:seed (:seed r)})]
    (is (= (:transaction-count r) (count (:transactions replay))))))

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

Also test that `report` covers every value `print-simulation-results` shows: performance, games without a winner, exceptions, replay seeds, game length, auctions, building shortages, unfinished games.

- [ ] **Step 2: Run `npm test`.** Expected: the new tests fail.

- [ ] **Step 3: Implement.** `play-game` binds `rng/*rng*` to `(rng/make seed)`, shuffles players with `rng/shuffle`, then calls `core/rand-game-end-state` with 1500, as `run-simulation` does. The winner's position is the index of `:winner-id` in the final state's `:players`. Rates are shares of all games played. Drop every `...-transactions` list and the two raw auction lists from the analysis. Error lines must count the lines `strip-ns-form` removes. A `decide` that throws during a game rethrows with "(line N)" added when SCI gives a line. `report` sections, in order: By strategy, Does going first help?, Game length, Auctions, Building shortages, Unfinished games, Errors and replay seeds, Speed. Leave out sections with nothing to show, and use player names, never seat letters.

- [ ] **Step 4: Run `npm test`.** Expected: 0 failures.

- [ ] **Step 5: Commit** `Play and summarize games per player`

---

### Task 3: Record a game for Replay

**Files:**
- Create: `game/replay.cljs`, with a test

**Interfaces:**
- Consumes: `play/spec`, `play/max-steps`, `labels/fix-names`
- Produces: `(record players seed) -> replay`, `(landings moves tx) -> [40 ints]`, `(frame-at-tx frames tx) -> index`

- [ ] **Step 1: Write the failing tests** (players in table order: Shark, Shark, Steady, Impulsive; seed 10, the mockup's game)

```clojure
(deftest records-the-mockup-game
  (let [r (replay/record ps 10)]
    (is (= 265 (count (:frames r))))   ; 264 turns, then the final state
    (is (= {:status :won :winner (:id (nth ps 2))} (select-keys (:outcome r) [:status :winner])))
    (is (= [0 0 5102 0] (:worth (last (:frames r)))))
    (is (= (map :id ps) (map :id (:players r))))
    (is (= r (replay/record ps 10)))
    (is (= r (edn/read-string (pr-str r))))))

(deftest log-reads-well
  (let [log (:log (replay/record ps 10))]
    (is (not-any? #(re-find #"MONOPOLY FORMED|!!!|\*|^[A-F] " (:text %)) log))
    (is (every? #(< -1 (:frame %) 265) log))
    (is (apply <= (map :frame log)))
    (is (= #{nil :monopoly :bankruptcy :rent} (set (map :moment log))))))

(deftest landings-count-up-to-a-point
  (is (= [2 0 1] (take 3 (replay/landings [[1 0] [3 2] [5 0] [9 1]] 5))))
  (is (= 40 (count (replay/landings [] 0)))))

(deftest unfinished-games-say-why
  (with-redefs [play/max-steps 20]
    (is (= :limit (get-in (replay/record ps 10) [:outcome :status]))))
  (with-redefs [strategies/decide-fn (fn [& _] (fn [& _] (throw (js/Error. "boom"))))]
    (is (= {:status :error :winner nil :message "boom"} (:outcome (replay/record ps 10))))))
```

- [ ] **Step 2: Run `npm test`.** Expected: the new tests fail.

- [ ] **Step 3: Implement.** Step `core/advance-board` from `core/init-game-state` with `rng/*rng*` bound to the seed. Players keep table order; nothing is shuffled. Add a frame after each step that adds a `:roll` transaction, and one for the final state. Frame n shows as "Turn n+1", and the final state as the last turn. Net worth is cash plus `util/player-property-sell-worth`, or 0 once bankrupt. `:moves` comes from `:move` transactions' `:after-cell`.

  For the log, swap seat ids for names in the whole game state with `walk/postwalk-replace` before calling `analysis/print-transaction-log`, so letters in card text are left alone. Capture its output, parse lines matching `[ n] text`, and strip the `*` and `!!!` markers. Rents of $300 or more are moments. Monopolies read "Nina buys Baltic Ave for $60 and completes the brown group", or for trades "Leo completes the orange group in a trade with Omar".

- [ ] **Step 4: Run `npm test`.** Expected: 0 failures.

- [ ] **Step 5: Commit** `Record games for replay`

---

### Task 4: Background worker and runner

**Files:**
- Create: `worker.cljs`, `runner.cljs`, with a runner test
- Modify: `shadow-cljs.edn`, `resources/public/index.html`

**Interfaces:**
- Consumes: `play/play-game`, `replay/record`, `player-eval/compile-player`
- Produces: `(runner/start! {:job :on-results :on-end}) -> stop!`, where
  - `on-results` gets a vector of new compact results, or one replay
  - `on-end` gets `{:status :done|:stopped|:failed :message string-or-nil :line int-or-nil}`, exactly once
  - optional for tests: `:spawn`, `:batch-size` (50), `:tick-ms` (1000), `:max-ticks` (30), `:flush-ms` (250)
- Messages are EDN strings. To the worker: one job, its `:seeds` holding only this batch. From it: `{:type :ready}`, `{:type :result :value v}`, `{:type :finished}`, `{:type :error :message :line}`.

`:spawn` is `(fn [on-message on-error] {:post! f :terminate! f})`. The default makes a real `js/Worker` from `/js/compiled/worker.js`.

- [ ] **Step 1: Write the failing tests** with a fake `:spawn` that records live workers and lets the test send replies

```clojure
(deftest replaces-the-worker-every-50-games)
;; 120 seeds: batches of 50, 50, 20; 3 spawned; never 2 alive; 120 results in order;
;; on-end once with {:status :done}; 0 alive afterwards
(deftest stop-keeps-results)
;; 3 results then stop!: they are flushed before on-end {:status :stopped}; 0 alive;
;; later messages from that worker are ignored; a second stop! does nothing
(deftest failures-end-the-run)
;; {:type :error :message "bad" :line 4} -> {:status :failed :message "bad" :line 4}, earlier results kept
;; worker load error -> {:status :failed :message "Couldn't run the games. Reload the page and try again."}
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

- [ ] **Step 4: Implement the worker and build modules.** Copy the module layout from PR #11: `:shared {:entries []}`, `:app` and `:worker` depending on it, and `:web-worker true` on `:worker`. `index.html` loads `shared.js`, then `app.js`. Compile Lab code once per job, and post its error if there is one.

- [ ] **Step 5: Check.** Run `npm test` (0 failures) and `npm run release` (no warnings). `worker.js` must contain SCI and `app.js` must not: compare with `npm run build-report`. The old site still works.

- [ ] **Step 6: Commit** `Run games in one background worker`

---

### Task 5: New look, navigation and home

**Files:**
- Create: `resources/public/css/site.css`, `resources/public/fonts/`, `views/shell.cljs`, `views/parts.cljs`, `views/board.cljs`, `views/home.cljs`, `sample.cljs`, `e2e/server.js`, `e2e/site.spec.js`, `playwright.config.js`
- Modify: `index.html`, `routes.cljs`, `core.cljs`, `firebase.json`, `package.json`, `pr-build.yml`

**Interfaces:**
- Consumes: `strategies/entries`, `results/player-results`, `labels/square-label`
- Produces, `parts`: `[seat-dot color]`, `[win-bars rows fair-rate]` (rows from `player-results`), `[section title body]` (expandable), `[tabs {:selected :on-select :items [[key label]]}]`
- Produces, `board`: `[board {:frame :players :heat}]`; `:heat` is nil or 40 counts, `:frame` may be nil
- Produces, `routes`: `:home "/"`, `:showdown "/showdown"`, `:replay "/replay"`, `:lab "/lab"`. `/setup` and `/bulk-sim` open Showdown, `/single-game` opens Replay, `/player-lab` opens the Lab, and anything else opens home.

- [ ] **Step 1: Set up browser tests.** Add `@playwright/test` pinned to `1.63.0` and `"e2e": "playwright test"`. Two projects, 390x844 and 1440x900. `e2e/server.js` serves `resources/public` and falls back to `index.html`. In CI, run `npm run release`, `npx playwright install --with-deps chromium`, then the tests.

- [ ] **Step 2: Write the failing tests**

```js
const noSideScroll = async p => expect(await p.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBe(0)

test('home explains the site and leads to a showdown', async ({page}) => {
  await page.goto('/')
  await expect(page.getByRole('heading', {level: 1})).toHaveText('Which Monopoly strategy wins the most?')
  await expect(page.getByText('Leo won 40% of 500 games')).toBeVisible()
  await expect(page.getByRole('heading', {name: 'The strategies'})).toBeVisible()
  await noSideScroll(page)
  await page.getByRole('button', {name: 'Start a showdown'}).click()
  await expect(page).toHaveURL(/\/showdown$/)
})
// old links: each of /setup /bulk-sim /single-game /player-lab marks the right navigation item
// as current; /nope shows home. Old screens still render inside the new shell until Tasks 6 to 8.
// every request the home page makes goes to the site itself
// at 360px wide, no sideways scrolling, and every button is at least 44px tall
```

- [ ] **Step 3: Run `npm run e2e -- --trace off`.** Expected: fails on the heading.

- [ ] **Step 4: Implement.** Port the mockup's CSS to `site.css`, dropping its `#mock` and `.phone` rules and turning its container queries into width queries. Remove Bootstrap from `index.html`. Self-host Jost 600 and Inter 400, 500 and 600 (latin woff2, from the `@fontsource` packages) with their licenses. Load the old styles only on routes that still show old screens. Respect `prefers-reduced-motion`.

  `sample.cljs` holds the real 500-game run (Leo, Shark, 200 wins; Maya, Shark, 182; Nina, Steady, 89; Omar, Impulsive, 27; 2 without a winner) and frame 190 of the seed-10 game from Task 3. In `firebase.json`, send `Cache-Control: no-cache` for `/js/**`, `/css/**` and `/index.html`, so scripts from different deploys never mix.

- [ ] **Step 5: Run `npm test` and the browser tests.** Expected: all pass. Compare screenshots at both sizes with the mockup.

- [ ] **Step 6: Commit** `Add the new look, navigation and home page`

---

### Task 6: Showdown

**Files:**
- Create: `views/setup.cljs`, `views/showdown.cljs`, `test/.../events_test.cljs`
- Modify: `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `e2e/site.spec.js`

**Interfaces:**
- Consumes: `table`, `runner/start!`, `results`, `parts/win-bars`
- Produces, state: `:table [player]`, and `:showdown {:games 100 :status :idle|:running|:done|:stopped|:failed :players :results :stats :total :message :started-at}`, where `:players` is copied from the table when the run starts
- Produces, events: `::start-showdown`, `::stop-run`, `::run-results run-id results`, `::run-ended run-id end`, and one `::table-...` event per `table` function, each of which saves the table
- Produces, effects: `:run/start {:run-id :job}`, `:run/stop`. One run exists at a time, kept as `:run {:id :owner}` where `:owner` is `:showdown`, `:replay` or `:lab`.
- Produces, view: `[setup/player-cards {:ordered? bool}]`, reused by Replay

- [ ] **Step 1: Write the failing event tests** (effects stubbed)

```clojure
(deftest stale-results-are-ignored)       ; ::run-results with an old run-id leaves the db unchanged
(deftest results-keep-their-own-players)  ; rename and change strategy mid-run: [:showdown :players] is unchanged
(deftest starting-another-run-stops-the-first)
;; a running showdown with 5 results, then a run owned by :replay starts:
;; showdown is {:status :stopped}, still has 5 results,
;; :message "Stopped after 5 games because another run started."
(deftest table-survives-a-reload)         ; the saved table is restored in order at start-up
```

- [ ] **Step 2: Write the failing browser tests**
  - 25 games: Run, wait for the end, headline matches `/won \d+% of the games|tied on/`, one bar per player, every section opens
  - 750 games: the warning shows; Stop within 3 seconds of the first result keeps the results and reads "Stopped after N games"
  - Two players on one strategy show as two rows, and "is mostly luck" appears
  - A taken name shows "That name is taken" and Run is disabled
  - During 100 games, the longest gap between animation frames stays under 200ms (desktop only)

- [ ] **Step 3: Run both suites.** Expected: the new tests fail.

- [ ] **Step 4: Implement.** Setup copy: "Seats and first turn are random every game, so nobody gets a lasting edge." Build setting controls from `strategies/entry`: a number input, a select or a switch. Seeds come from `rng/new-seed`. Recompute statistics once per `on-results`. Results have "Run it again", "Change players" and "Watch one game". Route `:showdown` to the new screen.

- [ ] **Step 5: Run both suites.** Expected: all pass. Compare with the mockup at both sizes.

- [ ] **Step 6: Commit** `Add Showdown with results per player`

---

### Task 7: Replay

**Files:**
- Create: `views/chart.cljs`, `views/replay.cljs`
- Modify: `views/board.cljs`, `db.cljs`, `events.cljs`, `subs.cljs`, `routes.cljs`, `e2e/site.spec.js`, `events_test.cljs`

**Interfaces:**
- Consumes: `setup/player-cards {:ordered? true}`, `board`, `replay/landings`, the run effects
- Produces, state: `:replay {:status :idle|:loading|:ready|:failed :data :frame 0 :playing? :fast? :heat? :tab :moments|:log|:numbers :message}`
- Produces: `[chart/net-worth {:frames :players :frame}]`

- [ ] **Step 1: Write the failing event tests:** `::tick` advances one frame and stops playing at the last; `::seek` clamps to the frames available; changing to another screen pauses.

- [ ] **Step 2: Write the failing browser tests**
  - Move the second player up, watch the game, and the log's first roll is by that player
  - Setup has no button matching `/shuffle order|random/i`, and the first card reads "Goes first"
  - Play, pause, drag the slider, skip to the end: the board, standings, chart and log follow
  - No log entry later than the current turn is in the page, and the winner isn't named before the last turn
  - The heat map switch shows counts that change with the slider; it is off by default
  - "New game, same players" plays a different game with the same order

- [ ] **Step 3: Run both suites.** Expected: the new tests fail.

- [ ] **Step 4: Implement.** Setup copy: "The top player goes first. Use the arrows to change the order." One column of cards at every width. After a move, focus stays on the same player's arrow. Normal speed is 3 turns a second and Fast is 12. Heat colors are the mockup's five-step ramp from `rgb(207,232,213)` to `rgb(150,28,72)`, on a square root scale, with counts on the squares, ownership markers hidden and a key in the middle. `:limit` reads "This game reached the turn limit without a winner." and `:error` reads "This game stopped because of an error:" followed by the message.

- [ ] **Step 5: Run both suites.** Expected: all pass. Compare with the mockup at both sizes, with the heat map on and off.

- [ ] **Step 6: Commit** `Add Replay with a heat map`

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
  - On a phone: Code, Opponents and Results tabs, Run always visible, and Run switches to Results

- [ ] **Step 2: Run both suites.** Expected: the new tests fail.

- [ ] **Step 3: Implement.** Your player is `{:id "you" :name "You" :strategy :custom}`, with three named opponents whose names and strategies can be changed. Say that your player gets a random seat each game. Keep the comparison thresholds from `views_simple.cljs` (1.2, 1.0, 0.8). Keep all of today's editor features. Save code as it changes, at most once a second.

- [ ] **Step 4: Remove the old site** and its dependencies. `grep -rE "re-com|spade|garden|views-simple|core.async" src deps.edn` finds nothing except core.async in `deps.edn` if the engine needs it. Add "Developing" to `README.md`: how to run, test and add a strategy.

- [ ] **Step 5: Run everything.** `npm test`, `npm run release` and the browser tests all pass. `git diff --check` is clean.

- [ ] **Step 6: Commit** `Rebuild the Lab and remove the old site`

---

### Task 9: Final checks

**Files:**
- Create: `e2e/soak.js`

- [ ] **Step 1: Write `e2e/soak.js`.** It plays a 750-game Showdown on the release build in desktop Chrome, logs the tab's memory every 50 games, and fails if it passes 1.5GB, the tab crashes, or fewer than 750 games finish.
- [ ] **Step 2: Run it** on its own. Expected: 750 games, under 1.5GB throughout. It takes several minutes, so it isn't part of CI.
- [ ] **Step 3: Go through every screen** at 360, 390, 768 and 1440px on the release build, by keyboard as well, against the mockup and the spec's "Other bugs to fix" list. Fix what differs.
- [ ] **Step 4: Check the pull request's preview site** loads, and that its scripts are sent with `no-cache`.
- [ ] **Step 5: Commit** `Add a long-run memory check` and update the pull request description.
