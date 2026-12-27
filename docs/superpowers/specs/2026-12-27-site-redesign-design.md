# Site redesign

Status: approved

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

Accounts, saving players to a server, competitions, brackets, leaderboards, the guided player builder, running games on several threads (PR #11), giving player logic a memory between games, and any change to the core `monopoly` library.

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

**Showdown** is many games between the same players. **Watch** is one game, watched turn by turn. **Lab** stays. "Replay" is only ever the button that plays a finished game again. "Play" goes, since visitors don't play. The ways players decide are called **strategies**.

## Players

Every seat is a player with a name and a strategy, for example "Leo, Shark".

- A new player gets a random common first name from a built-in list, never one already at the table. The name can be edited; names within a table must differ. A half-typed, empty or repeated name stays in the box with a message, and the run button is disabled until it's fixed.
- Each player has an id that stays the same if the name or strategy changes. Later settings will belong to the player, not the strategy.
- Results, charts and logs are all per player, so two players on the same strategy show up separately. A by-strategy view is one of the expandable sections.
- Showdown and Watch share the same table of players, and the browser remembers it, and its order, between visits.

## Turn order

Today a bulk run shuffles who goes first every game, a single game always uses the order on the setup screen, and neither says so.

- **Showdown** keeps shuffling the whole order every game. The setup screen says "Seats and first turn are random every game, so nobody gets a lasting edge." Results show how much going first helped.
- **Watch** plays in the order shown. Each card says "Goes first", "Second" and so on, with arrows to move a player. The top player goes first, and nothing about the order is random. The cards are in a single column at every width, so the order is clear.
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

Navigation is Showdown, Watch and Lab: a bottom bar on phones, a top bar on wider screens. The site name goes home. They are real links, so they open in a new tab and work with the back button.

**Home.** Leads with the many-games idea: a headline, a short explanation of the site, a sample result, and "Start a showdown" as the main button. Below: how it works in three steps, watching a single game, the strategies, and the Lab.

The sample result is a stored real run, labelled with its number of games, so nothing has to run on page load.

**Set up a showdown.** Number of games, then one card per player (2 to 6) with name, strategy and description, plus add, remove and shuffle strategies. The starting table is Shark, Steady, Cautious and Impulsive in place of four Steadys. One press starts it.

**Showdown results.** While running: progress, live results and Stop. Results lead with a plain headline ("Leo won 40% of the games"), then a win-rate bar per player against an even share, four key numbers, and expandable sections for everything in today's report: by strategy, by turn order, auctions, building shortages, game length, games with no winner, errors and seeds. A button opens Watch with the same players. When two players share a strategy, a line says the gap between them is mostly luck.

**Watch.** The same player cards, or straight to a game from the home page.
- The game is played in full first, then shown turn by turn on a drawn board: tokens, who owns what, houses and hotels, and the current event in the middle.
- Play/pause, normal/fast speed, a slider to jump to any turn, and skip to the end. Normal speed shows about three turns a second.
- Net worth standings and a net worth chart follow along.
- Below: Big moments (monopolies, bankruptcies, rents of $300 or more), the full log, and the game's numbers. Tapping an entry jumps to that turn. Nothing past the current turn is shown, so the ending isn't spoiled.
- The numbers fill in when the game ends. Until then the tab says so. They cover everything today's single-game screen shows: cash and properties in play, money to and from the bank, each player's cash, properties and status, bankruptcies, trades, and auctions started, sold and passed.
- At the end, a **Replay** button plays the same recorded game again from the first turn. "New game, same players" beside it plays a different one, and "Change players" goes back to the cards.
- A small Heat map switch beside the controls colors each square by how often it has been landed on so far in this game, from pale green through yellow and orange to dark red, with the count on the square and a key in the middle. Being sent to jail counts as a landing on jail. The ownership markers are hidden while it's on. It is off by default and follows the slider.
- A game that hits the turn limit or throws an error says so plainly.

**Lab, wide screens.** Editor and results side by side, with the editor given more room than now. Opponents, number of games and Run always visible.

**Lab, phones.** Code, Opponents and Results tabs, with Run always visible. Run switches to Results. Switching tabs hides the editor rather than closing it, so undo and the cursor survive.

**Lab, everywhere.** A line near the editor says "Your code starts fresh every 50 games, so it can't remember anything for longer than that." Code that uses `rand`, `rand-int`, `rand-nth` or `shuffle` gets the engine's seeded versions, so a game's seed plays the same game again.

## Running games in the background

Today games run on the page's own thread, which froze for 6 to 19 seconds at a time in testing. In this project they move to **one** background worker, used by Showdown, Watch and the Lab. Games still run one after another, so runs take about as long as now, but the page stays smooth.

- Stop ends the worker, so it takes effect at once, even while the worker is still starting. Results so far are kept.
- Each run gets a fresh worker, which is shut down when the run ends.
- **A fresh worker every 50 games.** Within a run, the worker is ended after 50 games and a new one carries on with the rest. Only one is ever alive. Visitors see one continuous run. The 50 is set in one place.
- **The worker is downloaded once.** The page fetches its script when Showdown, Watch or the Lab opens, and starts every worker from that copy. Losing the connection, or a new version of the site going live, doesn't break a run. If a page left open across an update downloads a newer worker than it can use, it says "The site was updated. Reload the page and try again."
- Starting any run stops the one in progress, which keeps its results so far. Moving to another screen doesn't stop a run.
- Each run has an id. Results from a stopped or replaced run are ignored.
- If the worker fails, the run ends with a message and keeps the results so far.
- Statistics are recomputed a few times a second at most, instead of after every game.

**Why every 50 games.** An unlimited cache in the core library grows by roughly 5MB per game ([details on PR #11](https://github.com/jmshelby/monopoly-web/pull/11#issuecomment-8127360794)). With one long-lived worker, a test run crashed the tab soon after 750 games, at about 4.5GB. Ending a worker frees its memory: four 50-game runs in a row stayed at 535 to 621MB, against 1,401MB when the workers were kept. Memory depends on the players: the heaviest table found, four Railroad Barons and two Cautious, peaked at 1,326MB. Fixing the cache itself stays out of scope.

**Known shortcoming.** Lab code restarts with each new worker, so a player that keeps a tally across games starts over every 50. Today a tally lasts the whole run. This is accepted until the cache is fixed; giving player logic a proper memory is separate, later work. `README.md` lists it.

**Run sizes.** 25, 50, 100, 250, 500 or 750 games (100 by default). The Lab takes any number from 1 to 750. Choosing 500 or more shows a small warning: "Big runs can take 10 minutes or more, and longer on a phone."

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
- `npm run watch` refers to two builds that don't exist.

## Technical shape

- **Worker build.** Two separate shadow-cljs builds: the page and the worker, each a single file. The code editor is only in the page and the Lab code evaluator only in the worker. The page needs some engine code for the strategy list, the board and the statistics, but never plays a game.
- **Caching.** Every address is sent with `no-cache`, so browsers check for new files on each visit and never mix old and new ones.
- **Messages** are plain data: requests carry player ids and strategies, seed and Lab code; replies carry one game's compact result, or a recorded game: its frames, log and numbers. Game states and functions never cross.
- **Frames** are recorded by stepping the engine's public `advance-board` with a bound seed. A frame holds the transaction count, token positions, cash, net worth, owners and houses. No engine change is needed. The same seed gives the same game only on the same platform, so tests and stored examples use games played in JavaScript.
- **Per-player results.** The worker shuffles the seats itself, using the engine's seeded `rng/shuffle`, instead of calling `run-simulation`. It then plays the seats in that order and maps the winning seat back to the player id. This was tried on 500 games and needs no engine change.
- **Heat map** counts come from the `:after-cell` of the game's `:move` transactions, sent with the recording.
- **Statistics** other than per-player wins still come from the engine's `calculate-statistics`, fed the compact results.
- **Charts and the board** are hand-drawn SVG, with no chart library.
- **The log** comes from the engine's `print-transaction-log`, with names in place of seat letters. It has these known problems, all logged in the core library. The site works around each in one file, `game/log.cljs`:
  - It misses monopolies formed by auctions and most formed by bankruptcies ([#45](https://github.com/jmshelby/monopoly/issues/45)). The site finds them by comparing who owns each group before and after every step.
  - It shows the wrong amount for house and hotel repair cards ([#46](https://github.com/jmshelby/monopoly/issues/46)). The site adds the payments up.
  - It prints raw data for mortgages lifted, mortgaged properties changing hands and buildings sold off, and has raw or misleading text for hotels, jail rolls and bank payments ([#47](https://github.com/jmshelby/monopoly/issues/47)). The site writes that text itself.
- **Bankruptcy to the bank** leaves the player's cash behind in the engine ([#48](https://github.com/jmshelby/monopoly/issues/48)). The site shows $0 once a player is out.
- **Trades can split a group that has houses** ([#49](https://github.com/jmshelby/monopoly/issues/49)), and very rarely that ends a game with an error. The site reports it, and a showdown carries on.
- **Core problems found along the way** are logged in the core repository with the site's workaround described, and worked around here. Core isn't changed.
- **Files.** Split the single views file by screen, with shared parts apart. Remove the unused `views.cljs` and re-com with its styles.
- **Addresses.** New ones are `/showdown`, `/watch` and `/lab`. Existing links (`/setup`, `/single-game`, `/bulk-sim`, `/player-lab`) keep working.

## Checks

- Unit tests for recorded games, landing counts, per-player results with a repeated strategy, unique names, turn order, strategy settings, compact results, big moments, games-count validation and ignoring stale runs, run on every pull request.
- Browser tests at 390px and 1440px that watch a game, replay it, toggle the heat map, run and stop a showdown, lose the connection during a run, run Lab code, and show a Lab error. No sideways scrolling on any screen. On GitHub they also run in WebKit, Safari's engine.
- A 100-game showdown finishes with no page freeze over 200ms. This is measured by hand, since shared machines make timing unreliable.
- A 750-game showdown finishes in desktop Chrome with the tab under 1.5GB throughout. This is run by hand before release, since it takes 11 to 14 minutes.

## Order of work

Each step leaves a working site. The old screens stay up until their replacements are ready.

1. The groundwork, with tests: strategies, players, playing games and the background worker.
2. New look, navigation and home.
3. Showdown, setup and results.
4. Watch, with the heat map.
5. The Lab, then removing what's left of the old site.
6. Final checks, then removing these planning documents before the pull request is merged.

The details are in the [implementation plan](../plans/2026-12-27-site-redesign.md). The approved look is the [mockup](2026-12-27-site-redesign-mockup.html); open it in a browser.

## Left to the builder

Exact spacing and shades, animation details, wording of small labels, message format, and test tooling.
