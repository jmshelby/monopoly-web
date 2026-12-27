# Site redesign

Status: draft, awaiting approval

## Why

The site looks too simple to people who open it, and it is poor on a phone. The long-term idea is a competition site where anyone, engineer or not, builds a Monopoly player and enters it in tournaments. This project is the step before that: get friends and Monopoly fans using the site because they are curious about what happens in a game.

## Goals

- A first-time visitor understands what the site is from the home page: computer players with different strategies play hundreds of games, and you see who wins.
- Someone on a phone can start a showdown or watch a game within two taps.
- Results are readable at a glance, with the detail still there for those who want it.
- Every screen works well at 360px wide and up.
- The Player Lab keeps everything it does today on desktop.
- The page stays responsive while games run.

## Not in this project

Accounts, saving players to a server, competitions, brackets, leaderboards, the guided player builder, running games on several threads (PR #11), and any change to the core `monopoly` library.

It would be a failure if the site got cluttered, or if the Lab lost abilities to suit phones.

## Approaches

1. **Restyle only.** New CSS on the current screens. Fast, but results stay walls of text and the freezes remain.
2. **Rebuild the screens on the current stack** (ClojureScript, re-frame), with games running in one background web worker. More work, but it fixes the readability and the freezing and keeps the engine running in the browser. **Chosen.**
3. **Move to a JavaScript framework.** More ready-made components, but a rewrite with no gain a visitor would see.

## Look

- Dark green background, mint accent, and the property colors for detail. No glow.
- Jost for headings, Inter for text, monospace only for code. Fonts are served from the site itself.
- Each seat has one color, used for its token, chart line and bars. Names always appear with the color.
- Touch targets are at least 44px and inputs 16px, so iPhones don't zoom in. Reduced-motion settings are respected.

## Names

**Showdown** is many games between the same players. **Replay** is one game, watched turn by turn. **Lab** stays. "Play" goes, since visitors don't play. The ways players decide are called **strategies**.

## Players

Every seat is a player with a name and a strategy, for example "Leo, Shark".

- A new player gets a random common first name from a built-in list, never one already at the table. The name can be edited; names within a table must differ.
- Each player has an id that stays the same if the name or strategy changes. Later settings will belong to the player, not the strategy.
- Results, charts and logs are all per player, so two players on the same strategy show up separately. A by-strategy view is one of the expandable sections.
- Showdown and Replay share the same table of players, and the browser remembers it, and its order, between visits.

## Turn order

Today a bulk run shuffles who goes first every game, a single game always uses the order on the setup screen, and neither says so.

- **Showdown** keeps shuffling the whole order every game. The setup screen says "Seats and first turn are random every game, so nobody gets a lasting edge." Results show how much going first helped.
- **Replay** plays in the order shown. Each card says "Goes first", "Second" and so on, with arrows to move a player. The top player goes first, and nothing about the order is random. The cards are in a single column at every width, so the order is clear.
- The official rule is that everyone rolls both dice, the highest roller starts, and play passes to the left. Shuffling gives everyone the same chance of starting. It also varies who follows whom, which is deliberate: fixed neighbors could skew the results.
- **Lab** keeps putting your player in a random seat each game, and says so.
- A player's color belongs to the player and doesn't change when the order does.

## Adding strategies

New strategies, and settings for them, should need no changes to the screens.

- One `strategies` namespace on the site is the only place that knows where strategies come from. It reads the engine's registry and can add ones defined on the site.
- An entry has an id, label, description, difficulty and a decide function. Dropdowns, descriptions, the home page and results are all built from the entries. No screen mentions a strategy by name, apart from the starting table and the stored sample result.
- An entry can also list settings, each with a key, label, kind (number, choice or on/off), default and limits. Setup shows controls for them. Such an entry supplies a function that takes the settings and returns the decide function.
- A player is `{:id :name :color :strategy :settings}`. Settings belong to the player, so two players can share a strategy with different settings.
- None of the five current strategies has settings, so visitors see no settings yet. The mechanism is tested with a test-only strategy.
- A remembered player whose strategy no longer exists falls back to the default strategy.

## Screens

Navigation is Showdown, Replay and Lab: a bottom bar on phones, a top bar on wider screens. The site name goes home.

**Home.** Leads with the many-games idea: a headline, a short explanation of the site, a sample result, and "Start a showdown" as the main button. Below: how it works in three steps, watching a single game, the strategies, and the Lab.

The sample result is a stored real run, labelled with its number of games, so nothing has to run on page load.

**Set up a showdown.** Number of games, then one card per player (2 to 6) with name, strategy and description, plus add, remove and shuffle strategies. The starting table is Shark, Steady, Cautious and Impulsive in place of four Steadys. One press starts it.

**Showdown results.** While running: progress, live results and Stop. Results lead with a plain headline ("Leo won 40% of the games"), then a win-rate bar per player against an even share, four key numbers, and expandable sections for everything in today's report: by strategy, by turn order, auctions, building shortages, game length, games with no winner and replay seeds. A button opens Replay with the same players. When two players share a strategy, a line says the gap between them is mostly luck.

**Replay.** The same player cards, or straight to a game from the home page.
- The game is played in full first, then replayed turn by turn on a drawn board: tokens, who owns what, houses and hotels, and the current event in the middle.
- Play/pause, normal/fast speed, a slider to jump to any turn, and skip to the end. Normal speed shows about three turns a second.
- Net worth standings and a net worth chart follow the replay.
- Below: Big moments (monopolies, bankruptcies, rents of $300 or more), the full log, and the game's numbers. Tapping an entry jumps to that turn. Nothing past the current turn is shown, so the ending isn't spoiled.
- A small Heat map switch beside the controls colors each square by how often it has been landed on so far in this game, from pale green through yellow and orange to dark red, with the count on the square and a key in the middle. Being sent to jail counts as a landing on jail. The ownership markers are hidden while it's on. It is off by default and follows the slider.
- A game that hits the turn limit or throws an error says so plainly.

**Lab, wide screens.** Editor and results side by side, with the editor given more room than now. Opponents, number of games and Run always visible.

**Lab, phones.** Code, Opponents and Results tabs, with Run always visible. Run switches to Results.

## Running games in the background

Today games run on the page's own thread, which froze for 6 to 19 seconds at a time in testing. In this project they move to **one** background worker, used by Showdown, Replay and the Lab. Games still run one after another, so runs take about as long as now, but the page stays smooth.

- Stop ends the worker, so it takes effect at once. Results so far are kept.
- Each run gets a fresh worker, which is shut down when the run ends.
- **A fresh worker every 50 games.** Within a run, the worker is ended after 50 games and a new one carries on with the rest. Only one is ever alive. Visitors see one continuous run.
- Starting any run stops the one in progress, which keeps its results so far. Moving to another screen doesn't stop a run.
- Each run has an id. Results from a stopped or replaced run are ignored.
- If the worker fails, the run ends with a message and keeps the results so far.
- Statistics are recomputed a few times a second at most, instead of after every game.

**Why every 50 games.** An unlimited cache in the core library grows by roughly 5MB per game ([details on PR #11](https://github.com/jmshelby/monopoly-web/pull/11#issuecomment-8127360794)). With one long-lived worker, a test run crashed the tab soon after 750 games, at about 4.5GB. Ending a worker frees its memory: four 50-game runs in a row stayed at 535 to 621MB, against 1,401MB when the workers were kept. Fixing the cache itself stays out of scope.

**Run sizes.** 25, 50, 100, 250, 500 or 750 games (100 by default). The Lab takes any number from 1 to 750. Choosing 500 or more shows a small warning: "Big runs can take several minutes, especially on a phone."

## Other bugs to fix

- Clearing the Lab's games box starts a run of "NaN" games that never finishes.
- Errors in Lab code only reach the browser console. Show the message, and the line when known.
- If a custom player throws, the engine's error is counted but not explained; if a run itself throws, progress never completes. Report both.
- An endless loop in Lab code hangs the tab. In a worker, Stop ends it. A game running longer than 30 seconds is stopped with a message.
- Results group players who share a strategy. They become per player.
- The Lab has no Stop button.
- Leaving the Lab loses your code. Keep it in the browser, with "Reset to the starter player".
- The starter code has stray backslashes in its comments.
- "Play!" leads to an empty page where you have to press "Play Game" too.
- The old "Roll Dice" button does nothing useful. Remove it.
- The Bootstrap stylesheet is requested over plain http, which browsers block on the live site. Remove it.
- Simulations stop a game after 1,000 steps. Use 1,500, the engine's own default for simulations, so fewer end without a winner.

## Technical shape

- **Worker build.** Three shadow-cljs modules: the page, the worker, and a shared one with the engine. The code editor loads only on the page and the Lab code evaluator only in the worker. The page needs the shared engine code for the strategy list, the board and the statistics, but never plays a game.
- **Messages** are plain data: requests carry player ids and strategies, seed and Lab code; replies carry replay frames, a log and summary, or one game's compact result. Game states and functions never cross.
- **Replay frames** are recorded by stepping the engine's public `advance-board` with a bound seed. A frame holds the transaction count, token positions, cash, net worth, owners and houses. No engine change is needed.
- **Per-player results.** The worker shuffles the seats itself, using the engine's seeded `rng/shuffle`, instead of calling `run-simulation`. It then plays the seats in that order and maps the winning seat back to the player id. This was tried on 500 games and needs no engine change.
- **Heat map** counts come from the `:after-cell` of the game's `:move` transactions, sent with the replay.
- **Statistics** other than per-player wins still come from the engine's `calculate-statistics`, fed the compact results.
- **Charts and the board** are hand-drawn SVG, with no chart library.
- **Files.** Split the single views file by screen, with shared parts apart. Remove the unused `views.cljs` and re-com with its styles.
- **Addresses.** Existing links (`/setup`, `/single-game`, `/bulk-sim`, `/player-lab`) keep working.

## Checks

- Unit tests for replay frames, landing counts, per-player results with a repeated strategy, unique names, turn order, strategy settings, compact results, big moments, games-count validation and ignoring stale runs, run on every pull request.
- A browser test at 390px and 1440px that watches a game, toggles the heat map, runs and stops a showdown, runs Lab code, and shows a Lab error. No sideways scrolling on any screen.
- A 100-game showdown finishes with no page freeze over 200ms.
- A 750-game showdown finishes in desktop Chrome with the tab under 1.5GB throughout. This is run by hand before release, since it takes minutes.

## Order of work

Each step leaves a working site. The old screens stay up until their replacements are ready.

1. The groundwork, with tests: strategies, players, playing games and the background worker.
2. New look, navigation and home.
3. Showdown, setup and results.
4. Replay, with the heat map.
5. The Lab, then removing what's left of the old site.

The details are in the [implementation plan](../plans/2026-12-27-site-redesign.md). The approved look is the [mockup](2026-12-27-site-redesign-mockup.html); open it in a browser.

## Left to the builder

Exact spacing and shades, animation details, wording of small labels, message format, and test tooling.
