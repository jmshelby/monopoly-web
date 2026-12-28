// Plays two showdowns of 750 games in a row in one tab, and checks that its
// memory stays under 1.5 GB. It takes 15 to 30 minutes, so it isn't part of
// the browser tests. Needs a release build, and Linux or macOS:
//   npm run release && node e2e/soak.js
const {execFileSync, spawn} = require('child_process')
const path = require('path')
const {chromium} = require('playwright')

const port = process.env.E2E_PORT || 18528
const games = 750
const limit = 1500 // MB

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

// The page and its worker share a process
const memory = async browser => {
  const {processInfo} = await browser.send('SystemInfo.getProcessInfo')
  const ids = processInfo.filter(({type}) => type === 'renderer').map(({id}) => id)
  const sizes = execFileSync('ps', ['-o', 'rss=', '-p', ids.join(',')], {encoding: 'utf8'})
  return Math.max(...sizes.trim().split(/\s+/).map(size => Math.round(size / 1024)))
}

const play = async (page, browser, start) => {
  const started = Date.now()
  let peak = 0
  let next = 0
  await page.getByRole('button', {name: start}).click()
  await page.getByRole('progressbar').waitFor()
  for (;;) {
    const done = await page.evaluate(() =>
      document.querySelector('[role=progressbar]')?.getAttribute('aria-valuenow'))
    const now = await memory(browser)
    peak = Math.max(peak, now)
    if (peak > limit) throw new Error(`The tab uses ${peak} MB after ${done} games`)
    if (!done) break
    if (Number(done) >= next) {
      console.log(`${done} games: ${now} MB, ${peak} MB at most, ${Math.round((Date.now() - started) / 1000)} s`)
      next += 50
    }
    await sleep(500)
  }
  await page.getByText(`${games}games played`).waitFor({timeout: 5000})
  console.log(`All ${games} games finished in ${Math.round((Date.now() - started) / 1000)} s, ${peak} MB at most`)
}

const main = async () => {
  const server = spawn(process.execPath, [path.join(__dirname, 'server.js'), port], {stdio: 'inherit'})
  const chrome = await chromium.launch()
  try {
    await sleep(1000)
    const page = await chrome.newPage({viewport: {width: 1440, height: 900}})
    const crashed = new Promise((_, reject) => page.on('crash', () => reject(new Error('The tab crashed'))))
    const browser = await chrome.newBrowserCDPSession()
    const soak = async () => {
      await page.goto(`http://localhost:${port}/showdown`)
      await page.getByRole('button', {name: String(games), exact: true}).click()
      await play(page, browser, `Run ${games} games`)
      await play(page, browser, 'Run it again')
    }
    await Promise.race([soak(), crashed])
  } finally {
    await chrome.close()
    server.kill()
  }
}

main().catch(error => {
  console.error(error.message)
  process.exitCode = 1
})
