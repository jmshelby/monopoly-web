# monopoly-web

Watch computer players with different strategies play Monopoly, in your browser. The games come from the [monopoly](https://github.com/jmshelby/monopoly) engine.

**https://monopolyistics.web.app/**

![A game in Watch: the board, with the net worth of each player beside it](docs/watch.png)

- **Showdown** plays up to 10,000 games (2,500 on a phone or tablet) between the same players and shows who wins the most.
- **Watch** shows one game, turn by turn.
- **Lab** is for writing your own player in Clojure and running it against others.

## Running it

You need Java, the [Clojure CLI](https://clojure.org/guides/install_clojure) and Node.js.

```bash
npm install
npm run watch    # then open http://localhost:8280
```

`npm run release` makes the version that goes live. There are two builds, and the site needs both: `app` is the page, and `worker` plays the games in the background. `npm run build-report` shows what takes up space in the page's script.

## Testing it

```bash
npm test         # unit tests, in Node

npx playwright install chromium    # once
npm run release && npm run e2e     # browser tests, on the built site
node e2e/soak.js                   # speed and memory of two runs of 1,000 games; options are in the file
```

## Adding a strategy

`src/jmshelby/monopoly_web/strategies.cljs` is the only place that knows where strategies come from. Menus, descriptions and results follow from it.

- One in the engine's `players/registry.cljc` shows up by itself, once `deps.edn` points to a version of the engine that has it.
- One that's only for the site goes in `*site-entries*`:

```clojure
{:id          :hoarder
 :label       "Hoarder"
 :description "Buys everything and never trades."
 :difficulty  :easy    ; or :medium, :hard
 :decide      hoarder/decide}
```

A strategy can also have settings, which visitors can change for each player. It then has `:settings` and `:make-decide` instead of `:decide`. The namespace's docstring says how.

## How a big run is shared

`runner.cljs` starts several workers, one fewer than the computer has cores, and at most two on a phone or tablet. Each worker gets a new game as soon as it finishes one, so faster cores play more games. When there are no games left, each worker is ended, which frees its memory.

Results come in the order the games finish, not the order of their seeds. A seed still always gives the same game.

## Known limitation

A player in the Lab can't remember anything from one game to the next, because its code starts again for every game. Something like a tally in an atom goes back to where it started.
