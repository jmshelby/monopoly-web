// Plays big runs in one tab, and shows how fast they go, how much memory the
// tab uses, and how long the page is too busy to react. Fails if the memory
// goes over 500 MB, plus 150 MB for each worker. It isn't part of the browser tests. Needs a release build,
// and Linux or macOS:
//   npm run release && node e2e/soak.js
//
// Options, with what they are if left out:
//   --games 1000      games in a run: one of the site's choices (any number in the Lab)
//   --runs 2          runs, one after another
//   --workers         at most this many workers (left out: what the site picks)
//   --table ordinary  or heavy: six players, whose games take the longest
//   --lab             play the starter player in the Lab instead of a showdown
const {execFileSync, spawn} = require('child_process')
const path = require('path')
const {parseArgs} = require('util')
const {chromium} = require('playwright')

const {values: options} = parseArgs({
  options: {
    games: {type: 'string', default: '1000'},
    runs: {type: 'string', default: '2'},
    workers: {type: 'string'},
    table: {type: 'string', default: 'ordinary'},
    lab: {type: 'boolean', default: false}
  }
})
const port = process.env.E2E_PORT || 18528
const games = Number(options.games)
const gamesText = games.toLocaleString('en-US')
const limit = workers => 500 + 150 * workers // MB

const strategies = {
  ordinary: ['steady', 'cautious', 'impulsive', 'shark'],
  heavy: ['railroad-baron', 'railroad-baron', 'railroad-baron', 'railroad-baron', 'cautious', 'cautious']
}[options.table]
const table = `[${strategies.map((strategy, i) =>
  `{:id "p${i}" :name "Player ${i + 1}" :color ${i} :strategy :${strategy} :settings {}}`).join(' ')}]`

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

// The page and its workers share a process
const memory = async browser => {
  const {processInfo} = await browser.send('SystemInfo.getProcessInfo')
  const ids = processInfo.filter(({type}) => type === 'renderer').map(({id}) => id)
  const sizes = execFileSync('ps', ['-o', 'rss=', '-p', ids.join(',')], {encoding: 'utf8'})
  return Math.max(...sizes.trim().split(/\s+/).map(size => Math.round(size / 1024)))
}

// Runs in the page before anything else does
const prepare = ({tableKey, table, workers}) => {
  localStorage.setItem(tableKey, table)
  if (workers) Object.defineProperty(navigator, 'hardwareConcurrency', {value: workers + 1})
  window.busy = []
  new PerformanceObserver(list => window.busy.push(...list.getEntries().map(({duration}) => duration)))
    .observe({type: 'longtask'})
}

const play = async (page, browser, click) => {
  await page.evaluate(() => { window.busy = [] })
  const started = Date.now()
  let peak = 0
  let next = 0
  let most = 0
  await click()
  await page.getByRole('progressbar').waitFor()
  for (;;) {
    const done = await page.evaluate(() =>
      document.querySelector('[role=progressbar]')?.getAttribute('aria-valuenow'))
    if (!done) break
    const now = await memory(browser)
    peak = Math.max(peak, now)
    most = Math.max(most, page.workers().length)
    if (peak > limit(most)) throw new Error(`The tab uses ${peak} MB after ${done} games`)
    if (Number(done) >= next) {
      console.log(`${done} games: ${now} MB, ${peak} MB at most, ${((Date.now() - started) / 1000).toFixed(1)} s`)
      next += games / 5
    }
    await sleep(100)
  }
  const ms = Date.now() - started
  await page.getByText(options.lab ? /^Your player won/ : `${gamesText}games played`).first().waitFor({timeout: 5000})
  const busy = await page.evaluate(() => window.busy)
  console.log(`All ${games} games finished in ${(ms / 1000).toFixed(1)} s with ${most} workers: ` +
    `${(1000 * games / ms).toFixed(1)} games a second, ${peak} MB at most. ` +
    `The page was busy for over 50 ms ${busy.length} times, ${Math.round(Math.max(0, ...busy))} ms at most.`)
}

const main = async () => {
  const server = spawn(process.execPath, [path.join(__dirname, 'server.js'), port], {stdio: 'inherit'})
  let chrome
  try {
    chrome = await chromium.launch()
    await sleep(1000)
    const page = await chrome.newPage({viewport: {width: 1440, height: 900}})
    await page.addInitScript(prepare, {tableKey: 'table', table, workers: Number(options.workers)})
    const crashed = new Promise((_, reject) => page.on('crash', () => reject(new Error('The tab crashed'))))
    const browser = await chrome.newBrowserCDPSession()
    const soak = async () => {
      await page.goto(`http://localhost:${port}/${options.lab ? 'lab' : 'showdown'}`)
      if (options.lab) await page.getByLabel('Games').fill(String(games))
      else await page.getByRole('button', {name: gamesText, exact: true}).click()
      const start = options.lab ? 'Run' : `Run ${gamesText} games`
      for (let run = 0; run < Number(options.runs); run++) {
        const name = run && !options.lab ? 'Run it again' : start
        await play(page, browser, () => page.getByRole('button', {name, exact: true}).click())
      }
    }
    await Promise.race([soak(), crashed])
  } finally {
    await chrome?.close()
    server.kill()
  }
}

main().catch(error => {
  console.error(error.message)
  process.exitCode = 1
})
