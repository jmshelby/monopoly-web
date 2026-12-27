# Site redesign

Status: draft, awaiting approval

## Why

The site looks too simple to people who open it, and it is poor on a phone. The long-term idea is a competition site where anyone, engineer or not, builds a Monopoly player and enters it in tournaments. This project is the step before that: get friends and Monopoly fans using the site because they are curious about what happens in a game.

## Goals

- Someone on a phone is watching a game within one tap of the home page.
- Results are readable at a glance, with the detail still there for those who want it.
- Every screen works well at 360px wide and up.
- The Player Lab keeps everything it does today on desktop.
- Long simulations never freeze or crash the page.

## Not in this project

Accounts, saving players to a server, competitions, brackets, leaderboards, the guided player builder, and changes to the game engine.

It would be a failure if the site got cluttered, or if the Lab lost abilities to suit phones.

## Approaches

1. **Restyle only.** New CSS on the current screens. Fast, but results stay walls of text and the freezes remain.
2. **Rebuild the screens on the current stack** (ClojureScript, re-frame), with games running in web workers. More work, but it fixes the real problems and keeps the engine running in the browser. **Chosen.**
3. **Move to a JavaScript framework.** More ready-made components, but a rewrite with no gain a visitor would see.

## Look

- Dark green background, mint accent, and the property colors for detail. No glow.
- Jost for headings, Inter for text, monospace only for code. Fonts are served from the site itself.
- Each seat has one color, used for its token, chart line and bars. Names always appear with the color.
- Touch targets are at least 44px and inputs 16px, so iPhones don't zoom in. Reduced-motion settings are respected.

## Screens

Navigation is Play, Simulate and Lab: a bottom bar on phones, a top bar on wider screens. The site name goes home.

**Home.** One-line pitch, a "Watch a game" button that starts one right away, a board picture, cards for Simulate and the Lab, and a short introduction to the player types.

**Play setup.** One card per seat (2 to 6) with a player type and its description, plus add, remove and shuffle. The default lineup becomes Shark, Steady, Cautious and Impulsive in place of four Steadys, which makes for better games. One press starts the game.

**Watching a game.**
- The game is played in full first, then replayed turn by turn on a drawn board: tokens, who owns what, houses and hotels, and the current event in the middle.
- Play/pause, normal/fast speed, a slider to jump to any turn, and skip to the end. Normal speed shows about three turns a second.
- Net worth standings and a net worth chart follow the replay.
- Below: Big moments (monopolies, bankruptcies, rents of $300 or more), the full log, and the game's numbers. Tapping an entry jumps to that turn. Nothing past the current turn is shown, so the ending isn't spoiled.
- A game that hits the turn limit or throws an error says so plainly.

**Simulate.** The same seat cards plus a number of games (50 to 2,000). While running: progress, live results and Stop. Results lead with a plain headline ("Shark won 69% of the games"), win-rate bars against an even share, four key numbers, then expandable sections for everything in today's report, including the replay seeds.

**Lab, wide screens.** Editor and results side by side, with the editor given more room than now. Opponents, number of games and Run always visible.

**Lab, phones.** Code, Opponents and Results tabs, with Run always visible. Run switches to Results.

## Simulation: what is wrong and the fix

Measured on the current build in headless Chromium, on a 4-core machine:

| Problem | Evidence | Fix |
|---|---|---|
| The page freezes during runs | Games run on the page's own thread; single freezes of 6 to 19 seconds. The "4 parallel" setting does nothing in a browser | Run games in web workers |
| Crashes on long runs (likely cause) | Memory grew from 5MB to 237MB over 50 games, because each result holds on to its whole game. 1,000 games would need roughly 4.6GB | Workers send back only small plain summaries; full games are dropped |
| Stop doesn't take effect promptly | Still running 6 seconds after pressing Stop | Stop terminates the workers |
| Slowdown as results add up | All statistics are recomputed after every game | Recompute a few times a second at most |

Use one worker fewer than the device's cores, at least 1 and at most 4. Each worker takes the next game when it finishes one, so a slow game doesn't hold up the rest.

A run has an id. Results from a run that was stopped or replaced are ignored. If a worker fails, the run ends with a message and keeps the results so far.

## Other bugs to fix

- Clearing the Lab's games box starts a run of "NaN" games that never finishes.
- Errors in Lab code only reach the browser console. Show the message, and the line when known.
- If a custom player throws, the engine's error is counted but not explained; if a run itself throws, progress never completes. Report both.
- An endless loop in Lab code hangs the tab. In a worker, Stop ends it. A game running longer than 30 seconds is stopped with a message.
- The Lab has no Stop button.
- Leaving the Lab loses your code. Keep it in the browser, with "Reset to the starter player".
- The starter code has stray backslashes in its comments.
- "Play!" leads to an empty page where you have to press "Play Game" too.
- The old "Roll Dice" button does nothing useful. Remove it.
- The Bootstrap stylesheet is requested over plain http, which browsers block on the live site. Remove it.
- Simulations stop a game after 1,000 steps. Use 1,500, the engine's own default, so fewer end without a winner.

## Technical shape

- **Worker build.** A second shadow-cljs module holds the engine and the Lab code evaluator. The page keeps only what it draws with.
- **Messages** are plain data: requests carry player types, seed and Lab code; replies carry replay frames, a log and summary, or one game's compact result. Game states and functions never cross.
- **Replay frames** are recorded by stepping the engine's public `advance-board` with a bound seed. A frame holds the transaction count, token positions, cash, net worth, owners and houses. No engine change is needed.
- **Statistics** still come from the engine's `calculate-statistics`, fed the compact results.
- **Charts and the board** are hand-drawn SVG, with no chart library.
- **Files.** Split the single views file by screen, with shared parts apart. Remove the unused `views.cljs` and re-com with its styles.
- **Addresses.** Existing links (`/setup`, `/single-game`, `/bulk-sim`, `/player-lab`) keep working.

## Checks

- Unit tests for replay frames, compact results, big moments, games-count validation and ignoring stale runs, run on every pull request.
- A browser test at 390px and 1440px that plays a game, runs and stops a simulation, runs Lab code, and shows a Lab error. No sideways scrolling on any screen.
- 1,000 games finish with memory staying roughly flat and no page freeze over 200ms.

## Order of work

Each step leaves a working site.

1. Workers, memory and the simulation bugs, with the screens otherwise as they are.
2. New look, navigation, home and setup.
3. Watching a game.
4. Simulate results.
5. The Lab.

## Left to the builder

Exact spacing and shades, animation details, wording of small labels, message format, and test tooling.
