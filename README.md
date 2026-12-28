# monopoly-web

Watch computer players with different strategies play Monopoly, in your browser. The games come from the [monopoly](https://github.com/jmshelby/monopoly) engine.

**https://monopolyistics.web.app/**

![A game in Watch: the board, with the net worth of each player beside it](docs/watch.png)

- **Showdown** plays up to 750 games between the same players and shows who wins the most.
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
node e2e/soak.js                   # memory during two runs of 750 games, 15 to 30 minutes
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

## Why the worker is replaced every 50 games

The engine has caches that grow with every game and are never emptied, by about 5 MB a game. One worker for a long run would use up the tab's memory. Ending a worker frees it, so `runner.cljs` ends it after 50 games and carries on with a new one. There's never more than one at a time, and visitors see a single run.

## Known limitation

A player in the Lab can't remember anything for longer than 50 games, because its code starts again with each new worker. Something like a tally in an atom goes back to where it started.
