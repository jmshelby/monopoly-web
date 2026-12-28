const {test, expect} = require('@playwright/test')

const noSideScroll = async p => expect(await p.evaluate(() =>
  ['html', 'body', '#app', 'main'].map(s => document.querySelector(s))
    .filter(e => e && e.scrollWidth > e.clientWidth).map(e => e.tagName))).toEqual([])

const scrolled = page => page.evaluate(() => Math.round(window.scrollY))

const scrollTo = (page, top) => page.evaluate(top => window.scrollTo(0, top), top)

const navItem = (page, name) =>
  page.getByRole('navigation').getByRole('link', {name, exact: true})

// The navigation item marked as the current screen, or none for home
const expectCurrent = async (page, name) => {
  await expect(page.getByRole('navigation').getByRole('link')).toHaveText(['Showdown', 'Watch', 'Lab'])
  await expect(page.locator('nav [aria-current=page]')).toHaveText(name ? [name] : [])
}

const homeHeading = page =>
  page.getByRole('heading', {name: 'Which Monopoly strategy wins the most?'})

const heading = page => page.getByRole('heading', {level: 1})
const button = (page, name) => page.getByRole('button', {name, exact: true})
const nameBox = (page, position) => page.getByLabel(`Name of player ${position}`, {exact: true})
const strategies = page => page.getByRole('combobox')
const bars = page => page.locator('.win')

const startShowdown = async (page, games) => {
  await page.goto('/showdown')
  const text = games.toLocaleString('en-US')
  await button(page, text).click()
  await button(page, `Run ${text} games`).click()
  await expect(heading(page)).toHaveText(`Running ${text} games`)
}

const finished = page =>
  expect(heading(page)).toHaveText(/won (more than )?\d+% of the games|tied on/, {timeout: 270000})

const openSections = page =>
  page.evaluate(() => document.querySelectorAll('details').forEach(section => section.open = true))

const doubleText = page => page.evaluate(() => {
  const all = [...document.querySelectorAll('#app, #app *:not(svg, svg *)')]
  // What was doubled before may still be on the page
  for (const e of all) e.style.fontSize = ''
  const sizes = all.map(e => [e, parseFloat(getComputedStyle(e).fontSize)])
  for (const [e, size] of sizes) e.style.fontSize = `${size * 2}px`
})

const firstResult = page => expect(bars(page).first()).toBeVisible({timeout: 60000})

let problems

test.beforeEach(({page}) => {
  problems = []
  page.on('pageerror', e => problems.push(e.message))
  page.on('console', m => m.type() === 'error' && problems.push(m.text()))
})

test.afterEach(() => expect(problems).toEqual([]))

test('home explains the site and leads to a showdown', async ({page}) => {
  await page.goto('/')
  await expect(page.getByRole('heading', {level: 1})).toHaveText('Which Monopoly strategy wins the most?')
  await expect(page.getByText('Leo won 40% of 500 games')).toBeVisible()
  await expect(page.getByText('Leo and Maya play the same strategy, so the gap between them is mostly luck.')).toBeVisible()
  await expect(page.getByRole('heading', {name: 'The strategies'})).toBeVisible()
  await expect(page.getByText('Easy to beat').first()).toBeVisible()
  await expect(page.getByText('Write the code for your own player')).toBeVisible()
  await noSideScroll(page)
  await page.getByRole('link', {name: 'Start a showdown'}).click()
  await expect(page).toHaveURL(/\/showdown$/)
})

test('the board on home says who is who', async ({page}) => {
  await page.goto('/')
  const names = ['Maya', 'Leo', 'Nina', 'Omar']
  await expect(page.locator('.key li')).toHaveText(names)
  const colors = await page.locator('.key .dot').evaluateAll(all => all.map(e => getComputedStyle(e).backgroundColor))
  // The tokens are drawn in the same order
  expect(await page.locator('.board circle').evaluateAll(all => all.map(e => getComputedStyle(e).fill))).toEqual(colors)
  await expect(page.getByRole('img')).toHaveAccessibleName(
    /^Game board, turn 122 of 206\. Maya owns 5 properties, .* and Omar owns \d+ properties\.$/)
})

test('home leads to a single game and to the Lab', async ({page}) => {
  // Going back and not loading the page again, as Safari logs an error if a page is left while it's loading
  await page.goto('/')
  for (const [name, address] of [['Watch one game', '/watch'],
                                 ['Open the Player Lab', '/lab'],
                                 ['Watch a game', '/watch']]) {
    await page.getByRole('link', {name}).click()
    await expect(page).toHaveURL(address)
    await page.goBack()
    await expect(page).toHaveURL('/')
  }
})

test('a new screen starts at its top', async ({page}) => {
  await page.goto('/')
  await page.getByRole('link', {name: 'Open the Player Lab'}).scrollIntoViewIfNeeded()
  expect(await scrolled(page)).toBeGreaterThan(0)
  await page.getByRole('link', {name: 'Open the Player Lab'}).click()
  await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  // The keyboard and screen readers carry on from there too
  await expect(page.locator('main')).toBeFocused()
})

test('back and forward return to where the visitor was', async ({page}) => {
  // So the setup screen is long enough to scroll on a desktop too
  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await scrollTo(page, 700)
  expect(await scrolled(page)).toBe(700)
  await navItem(page, 'Watch').click()
  await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await scrollTo(page, 90)

  // Home again, but as a new stop
  await page.getByRole('link', {name: 'Monopolyistics'}).click()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await scrollTo(page, 300)

  await page.goBack()
  await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(90)
  await page.goBack()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(700)
  await page.goForward()
  await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(90)

  // Phones often load a page again when the visitor returns to it
  await page.reload()
  await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(90)
  await page.goForward()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(300)
})

test('two steps back at once return to where the visitor was', async ({page}) => {
  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await scrollTo(page, 700)
  await navItem(page, 'Watch').click()
  await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
  await page.getByRole('link', {name: 'Monopolyistics'}).click()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await scrollTo(page, 300)

  // As from the menu of the back button. Home is on screen before and after.
  await page.evaluate(() => history.go(-2))
  await expect.poll(() => scrolled(page)).toBe(700)
  await page.evaluate(() => history.go(2))
  await expect.poll(() => scrolled(page)).toBe(300)
})

test('every address keeps its own place, also when two show the same screen', async ({page}) => {
  // So both screens are long enough on a desktop too
  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  for (const [address, link, heading] of [['/?from=a-friend', 'Monopolyistics', homeHeading(page)],
                                          ['/setup', 'Showdown', page.getByRole('heading', {name: 'Set up a showdown'})]]) {
    await page.goto(address)
    await expect(heading).toBeVisible()
    await scrollTo(page, 150)
    await page.getByRole('link', {name: link, exact: true}).click()
    await expect(page).not.toHaveURL(address)
    await expect.poll(() => scrolled(page), address).toBe(0)
    await scrollTo(page, 100)
    await page.reload()
    await expect(heading).toBeVisible()
    await expect.poll(() => scrolled(page), address).toBe(100)

    await navItem(page, 'Lab').click()
    await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
    await expect.poll(() => scrolled(page), address).toBe(0)
    await page.goBack()
    await expect(heading).toBeVisible()
    await expect.poll(() => scrolled(page), address).toBe(100)
    await page.goBack()
    await expect(page).toHaveURL(address)
    await expect.poll(() => scrolled(page), address).toBe(150)
  }
})

test('going back again right away returns to the right places', async ({page}) => {
  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await scrollTo(page, 700)
  await navItem(page, 'Watch').click()
  await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await scrollTo(page, 90)
  await navItem(page, 'Lab').click()
  await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
  // The second step comes before, while or after the first one is drawn
  for (let wait = 0; wait < 24; wait += 2) {
    await page.evaluate(wait => {
      window.addEventListener('popstate', () => setTimeout(() => history.back(), wait), {once: true})
      history.back()
    }, wait)
    await expect(homeHeading(page)).toBeVisible()
    await expect.poll(() => scrolled(page), `after ${wait} ms`).toBe(700)
    await page.goForward()
    await expect(page.getByRole('heading', {name: 'Who’s at the table?'})).toBeVisible()
    await expect.poll(() => scrolled(page), `after ${wait} ms`).toBe(90)
    await page.goForward()
    await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
  }
})

test('a page that is killed without warning opens where the visitor was', async ({page}) => {
  // The last a page hears is that it's hidden. Leaving it to load it again says more, which this keeps quiet.
  await page.addInitScript(() =>
    window.addEventListener('pagehide', event => event.stopImmediatePropagation(), true))
  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await scrollTo(page, 700)
  await page.evaluate(() => {
    Object.defineProperty(document, 'visibilityState', {value: 'hidden'})
    document.dispatchEvent(new Event('visibilitychange', {bubbles: true}))
  })
  await page.reload()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(700)
})

test('loading a page again keeps the place when its fonts come later', async ({page}) => {
  // Something wider until then, so the text above takes up more room
  await page.route('**/css/site.css', async route => {
    const response = await route.fetch()
    const body = (await response.text()).replace(/(Inter|Jost),[^;]*;/g, '$1, monospace;')
    await route.fulfill({response, body})
  })
  let sendFonts
  const hold = () => new Promise(send => sendFonts = send)
  let held = Promise.resolve()
  await page.route('**/fonts/*', async route => {
    await held
    await route.continue()
  })
  const height = () => page.evaluate(() => document.documentElement.scrollHeight)
  const reload = async () => {
    held = hold()
    await page.reload({waitUntil: 'commit'})
    await expect(homeHeading(page)).toBeVisible()
    await expect.poll(() => scrolled(page)).toBe(700)
    return height()
  }

  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await page.evaluate(() => document.fonts.ready.then(() => {}))
  await scrollTo(page, 700)

  const early = await reload()
  sendFonts()
  await expect.poll(height).not.toBe(early)
  await expect.poll(() => scrolled(page)).toBe(700)

  // But someone who has gone on reading isn't pulled back
  await reload()
  await page.evaluate(() => window.dispatchEvent(new Event('wheel')))
  await scrollTo(page, 1200)
  sendFonts()
  await expect.poll(height).not.toBe(early)
  await page.evaluate(() => document.fonts.ready.then(() => {}))
  expect(await scrolled(page)).toBeGreaterThan(900)
})

test('turning a phone or resizing a window keeps the place on the screen', async ({page, isMobile, browserName}) => {
  const resize = async (width, height) => {
    await page.setViewportSize({width, height})
    await page.waitForFunction(size => matchMedia(size).matches, `(width: ${width}px) and (height: ${height}px)`)
    await page.evaluate(() => new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done))))
  }
  for (const [[width, height], [newWidth, newHeight]] of [
    [[375, 667], [667, 375]],
    [[390, 844], [844, 390]],
    [[700, 600], [700, 480]],
    [[800, 600], [700, 600]]]) {
    await page.setViewportSize({width, height})
    // A new address each time, as the browser remembers how far down the last one was
    await page.goto(`/?${width}`)
    await expect(homeHeading(page)).toBeVisible()
    await scrollTo(page, 900)
    for (const size of [[newWidth, newHeight], [width, height]]) {
      await resize(...size)
      expect(await scrolled(page), `${width} to ${newWidth}`).toBeGreaterThan(400)
      // Phones follow the text, which gets longer or shorter. Only Chrome also does that in a test.
      if (isMobile && browserName === 'chromium' && width < 400) await expect(page.locator('.how')).toBeInViewport()
    }
  }
})

test('a link to the screen that is open goes to its top', async ({page}) => {
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await scrollTo(page, 700)
  await page.getByRole('link', {name: 'Monopolyistics'}).click()
  await expect.poll(() => scrolled(page)).toBe(0)
  await expect(page).toHaveURL('/')
})

test('each screen has its own title', async ({page}) => {
  for (const [address, title] of [
    ['/', 'Monopolyistics'],
    ['/showdown', 'Showdown · Monopolyistics'],
    ['/watch', 'Watch · Monopolyistics'],
    ['/lab', 'Lab · Monopolyistics']]) {
    await page.goto(address)
    await expect(page).toHaveTitle(title)
  }
  await navItem(page, 'Watch').click()
  await expect(page).toHaveTitle('Watch · Monopolyistics')
  await page.goBack()
  await expect(page).toHaveTitle('Lab · Monopolyistics')
})

test('old links still work', async ({page}) => {
  for (const [address, item, heading] of [
    ['/setup', 'Showdown', 'Set up a showdown'],
    ['/bulk-sim', 'Showdown', 'Set up a showdown'],
    ['/single-game', 'Watch', 'Who’s at the table?'],
    ['/player-lab', 'Lab', 'Player Lab']]) {
    await page.goto(address)
    await expect(page.getByRole('heading', {name: heading})).toBeVisible()
    await expectCurrent(page, item)
  }
})

test('an unknown address shows home', async ({page}) => {
  await page.goto('/nope')
  await expect(homeHeading(page)).toBeVisible()
  await expectCurrent(page, null)
})

test('addresses work with a slash or something else added to the end', async ({page}) => {
  for (const address of ['/watch/', '/watch?from=a-friend', '/watch#top']) {
    await page.goto(address)
    await expectCurrent(page, 'Watch')
  }
})

test('navigation items are links, and the back button returns', async ({page}) => {
  await page.goto('/')
  await expectCurrent(page, null)
  for (const [name, address] of [['Showdown', '/showdown'], ['Watch', '/watch'], ['Lab', '/lab']]) {
    await expect(navItem(page, name)).toHaveAttribute('href', address)
    await navItem(page, name).click()
    await expect(page).toHaveURL(address)
    await expectCurrent(page, name)
  }
  await page.goBack()
  await expectCurrent(page, 'Watch')
  await page.goBack()
  await expectCurrent(page, 'Showdown')
  await page.getByRole('link', {name: 'Monopolyistics'}).click()
  await expect(page).toHaveURL('/')
  await expect(homeHeading(page)).toBeVisible()
})

test('home asks only the site itself for anything, and nothing may be reused without checking', async ({page, baseURL}) => {
  const responses = []
  page.on('response', r => responses.push(r))
  await page.goto('/', {waitUntil: 'networkidle'})
  await expect(homeHeading(page)).toBeVisible()
  expect(responses.length).toBeGreaterThan(4)
  for (const response of responses) {
    expect(response.url().startsWith(baseURL + '/'), response.url()).toBe(true)
    expect(response.headers()['cache-control'], response.url()).toBe('no-cache')
  }
  const loaded = await page.evaluate(() =>
    [...document.fonts].filter(f => f.status === 'loaded').map(f => `${f.family} ${f.weight}`))
  expect(loaded).toEqual(expect.arrayContaining(['Jost 600', 'Inter 400', 'Inter 500']))
})

test('everything fits and can be tapped at 360px', async ({page}) => {
  await page.setViewportSize({width: 360, height: 740})
  for (const address of ['/', '/showdown', '/watch', '/lab']) {
    await page.goto(address)
    await expect(page.getByRole('navigation')).toBeVisible()
    await noSideScroll(page)
    const small = await page.locator('button, a').evaluateAll(all => all
      .filter(e => e.getClientRects().length && e.getBoundingClientRect().height < 44)
      .map(e => e.textContent))
    expect(small, address).toEqual([])
  }
})

test('the board on home is as wide as the rest on a phone', async ({page}) => {
  for (const width of [360, 390, 480]) {
    await page.setViewportSize({width, height: 800})
    await page.goto('/')
    const wide = selector => page.locator(selector).first().evaluate(e => e.getBoundingClientRect().width)
    expect(await wide('.board')).toBe(await wide('.hero .panel'))
  }
})

test('everything still fits with text twice as large', async ({page}) => {
  for (const width of [360, 390, 768, 1440]) {
    await page.setViewportSize({width, height: 844})
    await page.goto('/')
    await expect(homeHeading(page)).toBeVisible()
    await doubleText(page)
    await noSideScroll(page)
    // Text reaching out of the box it's in, or over the text beside it
    const wrong = await page.evaluate(() => {
      const places = selector => [...document.querySelectorAll(selector)].map(e => {
        const range = document.createRange()
        range.selectNodeContents(e)
        const text = range.getBoundingClientRect()
        const {paddingLeft, paddingRight} = getComputedStyle(e.closest('.panel') || e.parentElement)
        const box = (e.closest('.panel') || e.parentElement).getBoundingClientRect()
        return {name: e.textContent, left: text.left, right: text.right, top: text.top, bottom: text.bottom,
                fits: text.left >= box.left + parseFloat(paddingLeft) - 1 &&
                      text.right <= box.right - parseFloat(paddingRight) + 1}
      })
      const all = places('nav a, header a, .win span, .win b, .hero h2, .hero .panel p')
      const over = (a, b) => a !== b && a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
      return [...all.filter(e => !e.fits).map(e => `${e.name} sticks out`),
              ...all.flatMap(a => all.filter(b => over(a, b)).map(b => `${a.name} is over ${b.name}`))]
    })
    expect(wrong, `at ${width}`).toEqual([])
  }
})

test('the bars stay in view on a phone, with the whole screen between them', async ({page}) => {
  await page.setViewportSize({width: 390, height: 700})
  for (const address of ['/', '/showdown']) {
    await page.goto(address)
    await expect(heading(page)).toBeVisible()
    const top = await page.getByRole('banner').boundingBox()
    const bottom = await page.getByRole('navigation').boundingBox()
    expect(top.y, address).toBe(0)
    expect(bottom.y + bottom.height, address).toBe(700)
    await scrollTo(page, 100000)
    expect(await scrolled(page), address).toBeGreaterThan(0)
    const moved = async (name, before) => Math.abs((await page.getByRole(name).boundingBox()).y - before.y)
    expect(await moved('banner', top), address).toBeLessThan(1)
    expect(await moved('navigation', bottom), address).toBeLessThan(1)
    // The end of the screen isn't behind the bar
    const main = await page.locator('main').boundingBox()
    expect(main.y + main.height, address).toBeLessThanOrEqual(bottom.y + 1)
  }
})

test('the button that starts a showdown stays above the bar at the bottom', async ({page}) => {
  await page.setViewportSize({width: 390, height: 700})
  await page.goto('/showdown')
  await button(page, '1,000').click()
  const run = button(page, 'Run 1,000 games')
  for (const top of [0, 200, 100000]) {
    await scrollTo(page, top)
    const {y, height} = await run.boundingBox()
    expect(y + height).toBeLessThanOrEqual((await page.getByRole('navigation').boundingBox()).y)
    await expect(run).toBeInViewport({ratio: 1})
  }
  await run.click()
  await expect(heading(page)).toHaveText('Running 1,000 games')
  await expect(heading(page)).toBeInViewport({ratio: 1})
  await button(page, 'Stop').click()
})

test('whatever a section shows has space under it', async ({page}) => {
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  expect(await page.evaluate(() => ['.wins', '.key', '.dim'].map(selector => {
    const section = document.createElement('details')
    section.open = true
    section.append(document.createElement('summary'), document.querySelector(`main ${selector}`).cloneNode(true))
    document.querySelector('main').append(section)
    return Math.round(section.getBoundingClientRect().bottom - section.lastChild.getBoundingClientRect().bottom)
  }))).toEqual([18, 18, 18])
})

test('nothing stays in the way in a short window', async ({page, isMobile}) => {
  for (const [width, height] of [[667, 375], [844, 390], [320, 256]]) {
    await page.setViewportSize({width, height})
    // A new address each time, as the browser remembers how far down the last one was
    await page.goto(`/?${width}`)
    await expect(homeHeading(page)).toBeVisible()
    await noSideScroll(page)
    for (const name of ['Showdown', 'Watch', 'Lab']) await expect(navItem(page, name)).toBeInViewport()
    await scrollTo(page, 400)
    expect(await scrolled(page)).toBe(400)
    await expect(page.getByRole('banner')).not.toBeInViewport()
    await expect(page.getByRole('navigation')).not.toBeInViewport()
    if (!isMobile) {
      await page.getByRole('link', {name: 'Start a showdown'}).focus()
      await page.keyboard.press('Shift+Tab')
      await expect(navItem(page, 'Lab')).toBeFocused()
      await expect(navItem(page, 'Lab')).toBeInViewport({ratio: 1})
    }
  }
})

test('bars, buttons and the current screen show with forced colors', async ({page, browserName}) => {
  test.skip(browserName === 'webkit', 'Safari has no forced colors')
  await page.emulateMedia({forcedColors: 'active'})
  await page.goto('/')
  const look = (selector, property) => page.locator(selector).first()
    .evaluate((e, property) => getComputedStyle(e)[property], property)
  const behind = await look('body', 'backgroundColor')
  for (const selector of ['.win i', '.win em', '.key .dot', '.button.go'])
    expect(await look(selector, 'backgroundColor'), selector).not.toBe(behind)
  await page.goto('/showdown')
  expect(await look('nav [aria-current=page]', 'backgroundColor')).not.toBe(behind)
})

test('where the keyboard is shows with forced colors', async ({page, browserName}) => {
  test.skip(browserName === 'webkit', 'Safari has no forced colors')
  for (const colorScheme of ['light', 'dark']) {
    await page.emulateMedia({forcedColors: 'active', colorScheme})
    await page.goto('/showdown')
    const text = await page.locator('main .dim').first().evaluate(e => getComputedStyle(e).color)
    for (const item of [navItem(page, 'Showdown'), button(page, '100'), button(page, 'Run 100 games'), nameBox(page, 1)]) {
      await item.focus()
      await expect(item).toHaveCSS('outline-style', 'solid')
      await expect(item).toHaveCSS('outline-color', text)
    }
  }
})

test('nothing moves by itself for visitors who prefer that', async ({page}) => {
  await page.emulateMedia({reducedMotion: 'reduce'})
  for (const address of ['/', '/showdown']) {
    await page.goto(address)
    await expect(page.locator('main a, main button').first()).toBeVisible()
    expect(await page.locator('body *').evaluateAll(all =>
      all.filter(e => parseFloat(getComputedStyle(e).transitionDuration)).map(e => e.outerHTML))).toEqual([])
  }
})

test('the site can be used with a keyboard', async ({page, isMobile}) => {
  test.skip(isMobile, 'Phones have no keyboard')
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  const focused = page.locator(':focus')
  for (const name of ['Monopolyistics', 'Showdown', 'Watch', 'Lab', 'Start a showdown']) {
    await page.keyboard.press('Tab')
    await expect(focused).toHaveText(name)
    expect(await focused.evaluate(e => getComputedStyle(e).outlineStyle)).toBe('solid')
  }
  // The bar at the top doesn't cover what's reached going up, and going to the bar doesn't scroll
  await page.getByRole('link', {name: 'Open the Player Lab'}).focus()
  for (const name of ['Watch a game', 'Watch one game', 'Start a showdown']) {
    await page.keyboard.press('Shift+Tab')
    await expect(focused).toHaveText(name)
    expect((await focused.boundingBox()).y).toBeGreaterThan(65)
  }
  await scrollTo(page, 100)
  await page.keyboard.press('Shift+Tab')
  await expect(focused).toHaveText('Lab')
  expect(await scrolled(page)).toBe(100)
  await page.keyboard.press('Tab')
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL('/showdown')
  await expect(page.getByRole('heading', {name: 'Set up a showdown'})).toBeVisible()
  // The next stop is on the new screen, not back at the top of the page
  await page.keyboard.press('Tab')
  await expect(page.locator('main :focus')).toBeVisible()
})

test('nothing covers what the keyboard moves to', async ({page, isMobile}) => {
  test.skip(isMobile, 'Phones have no keyboard')
  for (const [width, height] of [[390, 700], [1440, 600]]) {
    await page.setViewportSize({width, height})
    for (const address of ['/', '/showdown']) {
      await page.goto(address)
      await expect(heading(page)).toBeVisible()
      const total = await page.locator('main :is(a, button, select, input):enabled, main a').count()
      for (const key of ['Tab', 'Shift+Tab']) {
        await page.locator('main').focus()
        if (key === 'Shift+Tab') await page.locator('main :is(a, button:enabled)').last().focus()
        for (let i = 0; i < total - 1; i++) {
          await page.keyboard.press(key)
          const covered = await page.evaluate(() => {
            const element = document.activeElement
            const {left, right, top, bottom} = element.getBoundingClientRect()
            const at = y => document.elementFromPoint((left + right) / 2, y)
            return [top + 1, bottom - 1].filter(y => !element.contains(at(y))).map(() => element.outerHTML)
          })
          expect(covered, `${address} at ${width}, ${key}`).toEqual([])
        }
      }
    }
  }
})

test('scrolling keys work without clicking first in a narrow window', async ({page, isMobile}) => {
  test.skip(isMobile, 'Phones have no keyboard')
  await page.setViewportSize({width: 700, height: 600})
  for (const key of ['PageDown', 'Space', 'End']) {
    await page.goto('/')
    await expect(homeHeading(page)).toBeVisible()
    await page.keyboard.press(key)
    await expect.poll(() => scrolled(page), key).toBeGreaterThan(0)
  }
  // Also with the focus on a bar
  await page.goto('/')
  await page.keyboard.press('Tab')
  await expect(page.locator(':focus')).toHaveText('Monopolyistics')
  await page.keyboard.press('PageDown')
  await expect.poll(() => scrolled(page)).toBeGreaterThan(0)
})

test('scrolling keys work without clicking first', async ({page, isMobile}) => {
  test.skip(isMobile, 'Phones have no keyboard')
  await page.setViewportSize({width: 1440, height: 400})
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await page.keyboard.press('PageDown')
  await expect.poll(() => scrolled(page)).toBeGreaterThan(0)
  await navItem(page, 'Showdown').click()
  await expect(page.getByRole('heading', {name: 'Set up a showdown'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await page.keyboard.press('PageDown')
  await expect.poll(() => scrolled(page)).toBeGreaterThan(0)
})

// ======= Showdown ============================

test('a showdown runs to the end and shows who won', async ({page}) => {
  await startShowdown(page, 250)
  await expect(button(page, 'Stop')).toBeVisible()
  await firstResult(page)
  await expect(page.locator('h2').getByText(/so far$/)).toBeVisible()
  // Where everything is while the numbers change, also in open sections
  await openSections(page)
  await page.evaluate(() => {
    window.places = {}
    const look = () => {
      if (!document.querySelector('[role=progressbar]')) return
      document.querySelectorAll('.wins, .panel > p, .figs, summary, dt').forEach((e, i) =>
        (window.places[`${i} ${e.textContent.slice(0, 20).replace(/\d+/g, '#')}`] ||= new Set())
          .add(e.getBoundingClientRect().top))
      requestAnimationFrame(look)
    }
    look()
  })
  await finished(page)
  const places = await page.evaluate(() => Object.entries(window.places).map(([name, tops]) => [name, tops.size]))
  expect(places.length).toBeGreaterThan(50)
  expect(places.filter(([, tops]) => tops > 1)).toEqual([])
  await expect(bars(page)).toHaveCount(4)
  await expect(page.getByText('250games played')).toBeVisible()
  await expect(button(page, 'Stop')).toHaveCount(0)
  await expect(page.getByRole('progressbar')).toHaveCount(0)

  // Those from before are still open
  const sections = page.locator('details')
  expect(await sections.count()).toBeGreaterThan(3)
  for (const section of await sections.all()) {
    if (await section.locator('dl').isVisible()) await section.locator('summary').click()
    await expect(section.locator('dl')).toBeHidden()
    await section.locator('summary').click()
    await expect(section.locator('dl')).toBeVisible()
  }
  await noSideScroll(page)

  const headline = await heading(page).textContent()
  await button(page, 'Change players').click()
  await expect(heading(page)).toHaveText('Set up a showdown')
  await expect(heading(page)).toBeFocused()
  await button(page, 'Back to the results').click()
  await expect(heading(page)).toHaveText(headline)
  await expect(heading(page)).toBeFocused()
})

test('the results so far have room for whatever they can say', async ({page}) => {
  await page.goto('/showdown')
  await nameBox(page, 1).fill('Bartholomew AB')
  await nameBox(page, 2).fill('Christopher AB')
  await button(page, '1,000').click()
  await button(page, 'Run 1,000 games').click()
  await firstResult(page)
  for (const width of [320, 360, 390, 430, 440, 560, 768, 1440]) {
    await page.setViewportSize({width, height: 844})
    const tooHigh = await page.evaluate(() => [...document.querySelectorAll('.steady')].flatMap(e => {
      const height = e.getBoundingClientRect().height
      return [...e.querySelectorAll('[data-text]')].map(hidden => {
        // As if it said this and had no room for anything else
        const copy = e.cloneNode(true)
        copy.querySelectorAll('i').forEach(i => i.remove())
        copy.querySelector('span').textContent = hidden.dataset.text
        e.after(copy)
        const needs = copy.getBoundingClientRect().height
        copy.remove()
        return needs > height + 0.5 ? hidden.dataset.text : null
      }).filter(Boolean)
    }))
    expect(tooHigh, `at ${width}`).toEqual([])
    await noSideScroll(page)
  }
  expect(await page.locator('.steady').count()).toBe(3)
  await button(page, 'Stop').click()
})

test('a showdown fits on a phone with text twice as large', async ({page}) => {
  await page.setViewportSize({width: 390, height: 844})
  await page.goto('/showdown')
  await expect(heading(page)).toBeVisible()
  await doubleText(page)
  await noSideScroll(page)
  const numbers = await page.locator('.chips button').evaluateAll(all => all.map(e => {
    const range = document.createRange()
    range.selectNodeContents(e)
    const text = range.getBoundingClientRect(), box = e.getBoundingClientRect()
    return [e.textContent, text.left >= box.left + 2 && text.right <= box.right - 2]
  }))
  expect(numbers.filter(([, fits]) => !fits)).toEqual([])
  await button(page, '1,000').click()
  await button(page, 'Run 1,000 games').click()
  await firstResult(page)
  await openSections(page)
  await doubleText(page)
  await noSideScroll(page)
  await button(page, 'Stop').click()
  await expect(page.getByText(/^Stopped after/)).toBeVisible()
  await openSections(page)
  await doubleText(page)
  await noSideScroll(page)
})

test('the navigation shows on every screen that a showdown is going', async ({page}) => {
  await startShowdown(page, 1000)
  const running = navItem(page, /^Showdown ?, running$/)
  await expect(running).toBeVisible()
  await navItem(page, 'Watch').click()
  await expect(running.locator('.running')).toBeInViewport({ratio: 1})
  await expect(navItem(page, 'Watch')).toBeVisible()
  await running.click()
  await button(page, 'Stop').click()
  await expect(navItem(page, 'Showdown')).toBeVisible()
  await expect(page.locator('nav .running')).toHaveCount(0)
})

test('stopping a big showdown keeps the results', async ({page}) => {
  await page.goto('/showdown')
  await button(page, '1,000').click()
  // Still under the mouse, which mustn't hide that it's chosen
  await expect(button(page, '1,000')).toHaveCSS('background-color', 'rgb(207, 232, 213)')
  await button(page, 'Run 1,000 games').click()
  await firstResult(page)
  await button(page, 'Stop').click()
  await expect(page.getByText(/^Stopped after \d+ games?\.$/)).toBeVisible({timeout: 3000})
  await expect(heading(page)).toHaveText(/won \d+% of the games|tied on|No game finished/)
  await expect(bars(page)).toHaveCount(4)
  const message = await page.getByText(/^Stopped after/).textContent()
  await page.waitForTimeout(2000)
  await expect(page.getByText(message, {exact: true})).toBeVisible()
  const [count] = message.match(/\d+/)
  await expect(page.getByText(`${count}${count === '1' ? 'game' : 'games'} played`)).toBeVisible()
})

test('players who share a strategy each get their own results', async ({page}) => {
  await page.goto('/showdown')
  await strategies(page).nth(0).selectOption({label: 'Shark'})
  await strategies(page).nth(1).selectOption({label: 'Shark'})
  await nameBox(page, 1).fill('Boardwalk')
  await nameBox(page, 2).fill('*Leo*')
  await button(page, '1,000').click()
  await button(page, 'Run 1,000 games').click()
  await firstResult(page)
  await button(page, 'Stop').click()
  await expect(page.getByText(/^Stopped after/)).toBeVisible()
  for (const name of ['Boardwalk', '*Leo*'])
    await expect(bars(page).filter({hasText: name})).toContainText('Shark')
  await expect(page.getByText('Boardwalk and *Leo* play the same way, so any gap between them is mostly luck.')).toBeVisible()
})

test('a name that is taken waits until it is free', async ({page}) => {
  await page.goto('/showdown')
  await nameBox(page, 1).fill('Leo B')
  await nameBox(page, 2).fill('leo b')
  await expect(page.getByText('That name is taken')).toBeVisible()
  await expect(button(page, 'Run 100 games')).toBeDisabled()
  await expect(button(page, 'Run 100 games')).toHaveAccessibleDescription('Player 2 needs another name first.')
  await nameBox(page, 3).focus()
  await expect(nameBox(page, 2)).toHaveValue('leo b')
  await page.getByRole('button', {name: 'Remove Leo B'}).click()
  await expect(page.getByText('That name is taken')).toHaveCount(0)
  await expect(nameBox(page, 1)).toHaveValue('leo b')
  await expect(button(page, 'Run 100 games')).toBeEnabled()
  await expect(page.getByText('needs another name')).toHaveCount(0)
})

test('a name is used when it is finished, and the card keeps its shape', async ({page}) => {
  await page.goto('/showdown')
  await nameBox(page, 1).fill('Leo B')
  await nameBox(page, 1).press('Enter')
  await expect(nameBox(page, 1)).toBeFocused()
  // Of all parts of the card, once they've been drawn
  const places = () => page.evaluate(() => new Promise(done => requestAnimationFrame(() => requestAnimationFrame(() =>
    done([...document.querySelectorAll('.seat')].slice(0, 2).flatMap(card => [card, card.querySelector('select')])
      .map(e => JSON.stringify(e.getBoundingClientRect())))))))
  const before = await places()
  for (const [text, message] of [['', 'Enter a name'], ['B'], ['Bartholomew'], ['Bartholomew ABC', 'Use 14 characters or fewer']]) {
    await nameBox(page, 1).fill(text)
    if (message) await expect(page.getByText(message)).toBeVisible()
    expect(await places(), text).toEqual(before)
  }
  // Nor does anything move when a name is used, or what's pressed next would be missed
  await page.setViewportSize({width: 600, height: 1700})
  await nameBox(page, 1).fill('Bartholomew')
  await button(page, 'Add a player').click({delay: 100})
  await expect(page.locator('.seat')).toHaveCount(5)
  await nameBox(page, 1).fill('Leo B')
  await nameBox(page, 1).blur()
  // Other labels use the name once it's been handled, which a reload could come before
  await expect(page.getByRole('button', {name: 'Remove Leo B'})).toBeVisible()
  await page.reload()
  await expect(nameBox(page, 1)).toHaveValue('Leo B')
  await nameBox(page, 1).fill('Bartholomew')
  await nameBox(page, 1).press('Enter')
  await expect(page.getByRole('button', {name: 'Remove Bartholomew'})).toBeVisible()
  await page.reload()
  await expect(nameBox(page, 1)).toHaveValue('Bartholomew')
})

test('names can be typed with spaces', async ({page}) => {
  await page.goto('/showdown')
  await nameBox(page, 1).fill('')
  await expect(page.getByText('Enter a name')).toBeVisible()
  await nameBox(page, 1).pressSequentially('Mary  Ann ')
  await expect(nameBox(page, 1)).toHaveValue('Mary  Ann ')
  await nameBox(page, 1).blur()
  await expect(nameBox(page, 1)).toHaveValue('Mary Ann')
})

test('the table is remembered', async ({page}) => {
  await page.goto('/showdown')
  const names = () => page.locator('.nm').evaluateAll(all => all.map(e => e.value))
  await expect(nameBox(page, 1)).toBeVisible()
  const first = await names()
  expect(first).toHaveLength(4)
  await page.reload()
  await expect(nameBox(page, 1)).toBeVisible()
  expect(await names()).toEqual(first)

  await button(page, 'Add a player').click()
  await button(page, 'Add a player').click()
  await nameBox(page, 6).fill('Bartholomew AB')
  await strategies(page).nth(5).selectOption({label: 'Railroad Baron'})
  // The choice shows once it's been handled, which a reload could come before
  await expect(strategies(page).nth(5)).toHaveValue('railroad-baron')
  await page.reload()
  await expect(nameBox(page, 6)).toHaveValue('Bartholomew AB')
  await expect(strategies(page).nth(5)).toHaveValue('railroad-baron')
  await expect(page.locator('.seat')).toHaveCount(6)
})

test('one press too many on Add a player changes nothing', async ({page, isMobile}) => {
  await page.goto('/showdown')
  const add = button(page, 'Add a player')
  const place = await add.boundingBox()
  for (let i = 0; i < 2; i++) await add.click()
  await expect(page.locator('.seat')).toHaveCount(6)
  const chosen = () => strategies(page).evaluateAll(all => all.map(e => e.value))
  const before = await chosen()
  const {x, y, width, height} = await add.boundingBox()
  expect([x, width]).toEqual([place.x, place.width])
  await expect(add).toBeDisabled()
  for (let i = 0; i < 3; i++) await page.mouse.click(x + width / 2, y + height / 2)
  if (!isMobile) {
    await add.focus()
    for (let i = 0; i < 3; i++) await page.keyboard.press('Enter')
    await expect(add).toBeFocused()
  }
  expect(await chosen()).toEqual(before)
  await expect(page.locator('.seat')).toHaveCount(6)
  await page.getByRole('button', {name: 'Remove'}).first().click()
  await expect(add).toBeEnabled()
})

test('the button that starts a showdown goes along with the rest in a short window', async ({page}) => {
  for (const [width, height] of [[667, 375], [390, 400], [1440, 420]]) {
    await page.setViewportSize({width, height})
    await page.goto('/showdown')
    await expect(heading(page)).toBeInViewport()
    await expect(button(page, 'Run 100 games')).not.toBeInViewport()
  }
})

test('a run goes on when its screen is left, with the players it started with', async ({page}) => {
  await startShowdown(page, 250)
  await firstResult(page)
  const names = await bars(page).locator('span').allTextContents()
  await navItem(page, 'Watch').click()
  await expect(bars(page)).toHaveCount(0)
  await page.getByRole('navigation').getByRole('link', {name: 'Showdown'}).click()
  await expect(heading(page)).toHaveText(/^Running 250 games$|won|tied/)
  expect((await bars(page).locator('span').allTextContents()).sort()).toEqual(names.sort())
  await finished(page)
  await expect(page.getByText('250games played')).toBeVisible()
})

test('a showdown leads to a game with the same players', async ({page}) => {
  await startShowdown(page, 1000)
  await firstResult(page)
  await button(page, 'Stop').click()
  const names = await bars(page).locator('span').allTextContents()
  await button(page, 'Watch one game').click()
  await expect(page).toHaveURL('/watch')
  await gameReady(page)
  expect((await page.locator('.stand > span:nth-child(2)').allTextContents()).sort()).toEqual(names.sort())
})

test('a showdown is smooth, and needs no connection once it has started', async ({page, context, isMobile}) => {
  test.skip(isMobile, 'Once is enough')
  await startShowdown(page, 1000)
  await firstResult(page)
  await context.setOffline(true)
  await page.evaluate(() => {
    let last = performance.now()
    window.longestGap = 0
    const frame = now => {
      window.longestGap = Math.max(window.longestGap, now - last)
      last = now
      requestAnimationFrame(frame)
    }
    requestAnimationFrame(frame)
  })
  await finished(page)
  await expect(page.getByText('1,000games played')).toBeVisible()
  await expect(page.getByText(/^1,000 games in .+ · .+ games a second$/)).toBeVisible()
  if (!process.env.CI) expect(await page.evaluate(() => window.longestGap)).toBeLessThan(200)
})

test('without a connection, a showdown says so and can be tried again', async ({page, context}) => {
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await context.setOffline(true)
  await navItem(page, 'Showdown').click()
  await button(page, '1,000').click()
  await button(page, 'Run 1,000 games').click()
  await expect(page.getByText("Couldn't load the games. Check your connection and try again.")).toBeVisible()
  await context.setOffline(false)
  await button(page, 'Run it again').click()
  await firstResult(page)
  await button(page, 'Stop').click()
  await expect(page.getByText(/^Stopped after/)).toBeVisible()
  // The browser and the site both log the failed downloads, in words that differ between browsers
  problems = problems.filter(p => !/^Failed to load resource|Failed to fetch|Load failed/.test(p))
})

test('a showdown can be set up and run with a keyboard', async ({page, isMobile}) => {
  test.skip(isMobile, 'Phones have no keyboard')
  await page.goto('/showdown')
  const focused = page.locator(':focus')
  await button(page, '1,000').focus()
  await page.keyboard.press('Space')
  await expect(button(page, '1,000')).toHaveAttribute('aria-pressed', 'true')

  await button(page, 'Add a player').focus()
  await page.keyboard.press('Enter')
  await expect(page.locator('.seat')).toHaveCount(5)
  await expect(focused).toHaveText('Add a player')

  // Removing a player moves on to the next one, or back if there's none
  const names = await page.locator('.nm').evaluateAll(all => all.map(e => e.value))
  const remove = page.getByRole('button', {name: 'Remove'})
  await remove.nth(1).focus()
  await page.keyboard.press('Enter')
  await expect(focused).toHaveAttribute('aria-label', `Remove ${names[2]}`)
  await remove.last().focus()
  await page.keyboard.press('Enter')
  await expect(focused).toHaveAttribute('aria-label', `Remove ${names[3]}`)
  await page.keyboard.press('Enter')
  await expect(focused).toHaveText('Add a player')

  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Shuffle strategies')
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Run 1,000 games')
  await page.keyboard.press('Enter')
  await expect(focused).toHaveText('Running 1,000 games')
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Stop')
  await firstResult(page)
  await page.keyboard.press('Enter')
  await expect(page.getByText(/^Stopped after/)).toBeVisible()
  await expect(focused).toHaveJSProperty('tagName', 'H1')
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Run it again')

  // Also when it ends by itself
  await page.keyboard.press('Enter')
  await expect(focused).toHaveText('Running 1,000 games')
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Stop')
  await finished(page)
  await expect(focused).toHaveJSProperty('tagName', 'H1')
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Run it again')
})

// ======= Watch ===============================

const tab = (page, name) => page.getByRole('tab', {name, exact: true})
const slider = page => page.getByRole('slider', {name: 'Turn'})
const entries = page => page.locator('.list li')
const said = page => page.locator('.say')
const heat = page => page.getByRole('switch', {name: 'Heat map'})

// With the name of the player whose turn it is
const turn = async page => Number((await page.locator('.turn').textContent()).match(/^Turn (\d+)\D/)[1])
const atTurn = (page, turn) => expect(page.locator('.turn')).toHaveText(new RegExp(`^Turn ${turn}\\D`))
// New buttons ignore presses at first
const buttonsWork = page => page.waitForTimeout(600)
const seek = async (page, turn) => {
  await slider(page).fill(String(turn - 1))
  await atTurn(page, turn)
}
const skipToEnd = async page => {
  await button(page, 'Skip to the end').click()
  await expect(button(page, 'Replay')).toBeVisible()
  await buttonsWork(page)
}
const openTab = async (page, name) => {
  await tab(page, name).click()
  await expect(page.getByRole('tabpanel', {name})).toBeVisible()
}
const gameReady = async page => {
  await expect(tab(page, 'Big moments')).toBeVisible({timeout: 60000})
  await buttonsWork(page)
}

const names = page => page.locator('.nm').evaluateAll(all => all.map(e => e.value))

// Gives a test time for something else before a game to watch is ready
const holdGames = (page, ms) => page.addInitScript(ms => {
  const post = Worker.prototype.postMessage
  Worker.prototype.postMessage = function (message) {
    if (/:kind :watch/.test(message)) setTimeout(() => post.call(this, message), ms)
    else post.call(this, message)
  }
}, ms)

const startGame = async page => {
  await page.goto('/watch')
  await button(page, 'Watch the game').click()
  await gameReady(page)
}

// What a visitor sees of the game
const look = async page => ({
  board: await page.locator('.board').innerHTML(),
  standings: await page.locator('.standings').textContent(),
  chart: await page.locator('.chart').innerHTML(),
  log: await entries(page).allTextContents()
})

test('the players play in the order of the cards', async ({page}) => {
  await page.goto('/watch')
  await expect(page.locator('.pos')).toHaveText(['Goes first', 'Second', 'Third', 'Fourth'])
  await expect(page.getByRole('button', {name: /shuffle order|random/i})).toHaveCount(0)
  const before = await names(page)
  await page.getByRole('button', {name: `Move ${before[1]} earlier`}).click()
  await expect.poll(() => names(page)).toEqual([before[1], before[0], before[2], before[3]])
  // Now at the top, so the other arrow is next
  await expect(page.locator(':focus')).toHaveAttribute('aria-label', `Move ${before[1]} later`)
  await button(page, 'Watch the game').click()
  await gameReady(page)
  await openTab(page, 'Full log')
  await seek(page, 1)
  await expect(entries(page).last()).toContainText(new RegExp(`^1${before[1]} rolls`))
})

test('a game plays by itself, and pauses', async ({page}) => {
  await startGame(page)
  await expect(button(page, 'Pause')).toBeVisible()
  const start = await turn(page)
  await expect.poll(() => turn(page)).toBeGreaterThan(start + 3)
  await button(page, 'Pause').click()
  await expect(button(page, 'Play')).toBeVisible()
  const paused = await turn(page)
  await page.waitForTimeout(1000)
  expect(await turn(page)).toBe(paused)
  await button(page, 'Normal speed').click()
  await expect(button(page, 'Fast speed')).toBeVisible()
  await button(page, 'Play').click()
  await expect.poll(() => turn(page), {timeout: 3000}).toBeGreaterThan(paused + 10)
  // Leaving pauses it, and it's still there afterwards
  await navItem(page, 'Lab').click()
  await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
  await navItem(page, 'Watch').click()
  await expect(button(page, 'Play')).toBeVisible()
  const left = await turn(page)
  await page.waitForTimeout(500)
  expect(await turn(page)).toBe(left)
})

// Follows the tokens for some time. Tells how many walks there were, and which
// tokens were in the middle of the board without being on their way to jail.
const followTokens = (page, ms) => page.evaluate(ms => new Promise(done => {
  const walks = new Set()
  const astray = []
  const end = performance.now() + ms
  const look = () => {
    const board = document.querySelector('.game .board')
    const {left, top, width} = board.getBoundingClientRect()
    for (const walk of document.getAnimations()) if (board.contains(walk.effect.target)) walks.add(walk)
    for (const token of board.querySelectorAll('circle')) {
      const box = token.getBoundingClientRect()
      const [x, y] = [box.left + box.width / 2 - left, box.top + box.height / 2 - top].map(n => n * 700 / width)
      const inMiddle = [x, y].every(n => n > 82 && n < 618)
      if (inMiddle && !token.parentNode.querySelector('path')) astray.push([Math.round(x), Math.round(y)])
    }
    if (performance.now() < end) requestAnimationFrame(look)
    else done({walks: walks.size, astray})
  }
  look()
}), ms)

test('tokens go around the board, and not across it', async ({page}) => {
  await startGame(page)
  const {walks, astray} = await followTokens(page, 8000)
  await expect(button(page, 'Pause')).toBeVisible()
  expect(walks).toBeGreaterThan(8)
  expect(astray).toEqual([])
})

test('tokens only walk when there is time for it', async ({page}) => {
  await startGame(page)
  await button(page, 'Normal speed').click()
  await page.waitForTimeout(500)
  expect((await followTokens(page, 1500)).walks).toBe(0)
  await seek(page, 5)
  await seek(page, 6)
  expect((await followTokens(page, 200)).walks).toBe(0)
  await page.emulateMedia({reducedMotion: 'reduce'})
  await button(page, 'Fast speed').click()
  await button(page, 'Play').click()
  expect((await followTokens(page, 1500)).walks).toBe(0)
  await expect(button(page, 'Pause')).toBeVisible()
})

test('everything follows the slider', async ({page}) => {
  await startGame(page)
  await openTab(page, 'Full log')
  await seek(page, 20)
  await expect(button(page, 'Play')).toBeVisible()
  await atTurn(page, 20)
  const at20 = await look(page)
  await expect(entries(page).first()).toContainText(/^20/)
  await seek(page, 40)
  await expect(entries(page).first()).toContainText(/^40/)
  const at40 = await look(page)
  for (const part of Object.keys(at20)) expect(at40[part], part).not.toEqual(at20[part])
  expect(at40.log.slice(-at20.log.length)).toEqual(at20.log)
  await seek(page, 20)
  await expect(entries(page).first()).toContainText(/^20/)
  expect(await look(page)).toEqual(at20)
  await expect(slider(page)).toHaveAttribute('aria-valuetext', 'Turn 20')

  // A press on an entry goes to its turn
  await entries(page).filter({hasText: /^12/}).first().getByRole('button').click()
  await atTurn(page, 12)
  await expect(entries(page).first()).toContainText(/^12/)
  await noSideScroll(page)
})

test('nothing gives away how the game ends', async ({page}) => {
  await startGame(page)
  await openTab(page, 'Full log')
  await seek(page, 10)
  await expect(entries(page).first()).toContainText(/^10/)
  const turns = (await entries(page).locator('span:first-child').allTextContents()).map(Number)
  expect(Math.max(...turns)).toBe(10)
  await expect(page.locator('main')).not.toContainText(/wins with|Nobody won/)
  await expect(page.getByRole('button', {name: /Replay|New game/})).toHaveCount(0)
  await openTab(page, 'Numbers')
  await expect(page.getByRole('tabpanel')).toHaveText('The numbers fill in when the game ends.')
  const last = Number(await slider(page).getAttribute('max')) + 1
  await expect(page.locator('main')).not.toContainText(new RegExp(`(?<![\\d,$])${last}(?!\\d)`)) // amounts aside
  await expect(page).toHaveTitle('Watch · Monopolyistics')

  await skipToEnd(page)
  await atTurn(page, last)
  await expect(page.getByRole('tabpanel')).toContainText('Rent paid')
  await expect(said(page)).toHaveText(/wins with a net worth of|Nobody won|because of an error|Everyone went bankrupt/)
})

test('the heat map counts the landings so far', async ({page}) => {
  await startGame(page)
  await seek(page, 5)
  await expect(heat(page)).toHaveAttribute('aria-checked', 'false')
  await expect(page.locator('.count')).toHaveCount(0)
  await heat(page).click()
  await expect(page.locator('.count')).toHaveCount(40)
  const total = async () => (await page.locator('.count').allTextContents()).reduce((sum, n) => sum + Number(n), 0)
  const few = await total()
  expect(few).toBeGreaterThanOrEqual(5)
  await seek(page, 60)
  await expect.poll(total).toBeGreaterThan(few + 30)
  await seek(page, 5)
  await expect.poll(total).toBe(few)
  await heat(page).click()
  await expect(page.locator('.count')).toHaveCount(0)
})

test('a replay is the same game, and needs no connection', async ({page, context}) => {
  await startGame(page)
  await openTab(page, 'Full log')
  await skipToEnd(page)
  await expect(button(page, 'Replay')).toBeFocused()
  const ending = await said(page).textContent()
  const lastEntry = await entries(page).first().textContent()
  await context.setOffline(true)
  await button(page, 'Replay').click()
  await atTurn(page, 1)
  await expect(button(page, 'Replay')).toHaveCount(0)
  await expect.poll(() => turn(page)).toBeGreaterThan(2)
  await skipToEnd(page)
  await expect(said(page)).toHaveText(ending)
  await expect(entries(page).first()).toHaveText(lastEntry)
})

test('a new game has the same players in the same order', async ({page}) => {
  await holdGames(page, 2000)
  await startGame(page)
  await openTab(page, 'Full log')
  await seek(page, 30)
  await expect(entries(page).first()).toContainText(/^30/)
  const first = await entries(page).allTextContents()
  await skipToEnd(page)
  await button(page, 'New game, same players').click()
  await expect(button(page, 'Stop')).toBeVisible()
  await gameReady(page)
  await seek(page, 30)
  await expect(entries(page).first()).toContainText(/^30/)
  const second = await entries(page).allTextContents()
  expect(second).not.toEqual(first)
  const starts = log => log.at(-1).match(/^1(.*?) rolls/)[1]
  expect(starts(second)).toBe(starts(first))
  await button(page, 'Change players').click()
  await expect(heading(page)).toHaveText('Who’s at the table?')
  await expect.poll(async () => (await names(page))[0]).toBe(starts(first))
})

test('pressing twice never loses the game', async ({page, isMobile}) => {
  await startGame(page)
  // Where a button was, so also on another one that takes its place
  const pressTwice = async name => {
    const {x, y, width, height} = await button(page, name).boundingBox()
    const press = () => page[isMobile ? 'touchscreen' : 'mouse'][isMobile ? 'tap' : 'click'](x + width / 2, y + height / 2)
    await press()
    await page.waitForTimeout(250)
    await press()
    await buttonsWork(page)
  }
  await pressTwice('Skip to the end')
  await expect(button(page, 'Replay')).toBeVisible()
  await pressTwice('Replay')
  await expect(button(page, 'Pause')).toBeVisible()
  await expect.poll(() => turn(page)).toBeGreaterThan(2)
  await skipToEnd(page)
  await pressTwice('Change players')
  await expect(heading(page)).toHaveText('Who’s at the table?')
})

test('a game pauses when the page is hidden', async ({page}) => {
  await startGame(page)
  await expect(button(page, 'Pause')).toBeVisible()
  await page.evaluate(() => {
    Object.defineProperty(document, 'hidden', {get: () => true})
    document.dispatchEvent(new Event('visibilitychange'))
  })
  await expect(button(page, 'Play')).toBeVisible()
})

test('amounts and the numbers fit', async ({page}) => {
  await startGame(page)
  await skipToEnd(page)
  const amount = page.locator('.stand span:last-child').first()
  const height = () => amount.evaluate(e => e.getBoundingClientRect().height)
  await amount.evaluate(e => e.textContent = '$5')
  const oneLine = await height()
  await amount.evaluate(e => e.textContent = '$10,841')
  expect(await height()).toBe(oneLine)
  expect(await amount.evaluate(e => e.scrollWidth - e.clientWidth)).toBeLessThanOrEqual(0)

  // The numbers make the page longer, and don't scroll in a box
  const panel = page.getByRole('tabpanel')
  await openTab(page, 'Numbers')
  expect(await panel.evaluate(e => e.scrollHeight - e.clientHeight)).toBeLessThanOrEqual(0)
})

test('home goes straight to a game with the saved table', async ({page}) => {
  await page.goto('/watch')
  await nameBox(page, 1).fill('Zelda')
  await strategies(page).nth(0).selectOption({label: 'Cautious'})
  await page.getByRole('link', {name: 'Monopolyistics'}).click()
  await page.getByRole('link', {name: 'Watch a game'}).click()
  await expect(page).toHaveURL('/watch')
  await gameReady(page)
  await expect(page.locator('.stand').filter({hasText: 'Zelda'})).toContainText('Cautious')
  await openTab(page, 'Full log')
  await expect(entries(page).last()).toContainText(/^1Zelda rolls/)
})

test('a game can be stopped or left before it is ready', async ({page}) => {
  await holdGames(page, 2000)
  await page.goto('/watch')
  await button(page, 'Watch the game').click()
  await expect(page.getByText('The whole game is played first')).toBeVisible()
  await buttonsWork(page)
  await button(page, 'Stop').click()
  await expect(heading(page)).toHaveText('Who’s at the table?')
  await page.waitForTimeout(4000)
  await expect(heading(page)).toHaveText('Who’s at the table?')

  // It gets ready while the visitor is elsewhere, and waits for them
  await button(page, 'Watch the game').click()
  await navItem(page, 'Lab').click()
  await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
  await expect.poll(() => page.workers().length, {timeout: 60000}).toBe(0)
  await navItem(page, 'Watch').click()
  await gameReady(page)
  await page.waitForTimeout(1000)
  await atTurn(page, 1)
  await expect(button(page, 'Play')).toBeVisible()
})

test('watching a game stops a showdown, which says so', async ({page}) => {
  await startShowdown(page, 1000)
  await firstResult(page)
  await navItem(page, 'Watch').click()
  await button(page, 'Watch the game').click()
  await gameReady(page)
  await navItem(page, 'Showdown').click()
  await expect(page.getByText(/^Stopped after \d+ games? because another run started\.$/)).toBeVisible()
  await expect(bars(page)).toHaveCount(4)
})

test('only one run goes on at a time', async ({page}) => {
  // Every run has workers of its own. Chromium gives one that has to stop two
  // seconds to finish what it's doing.
  const workersLeft = count => expect.poll(() => page.workers().length, {timeout: 10000}).toBe(count)
  const newWorkers = async (count, old = []) => {
    await expect.poll(() => page.workers().filter(worker => !old.includes(worker)).length).toBe(count)
    await workersLeft(count)
    const workers = page.workers()
    expect(workers.filter(worker => old.includes(worker))).toEqual([])
    return workers
  }
  await holdGames(page, 6000)
  await startShowdown(page, 1000)
  const poolSize = await page.evaluate(() => {
    const spare = Math.max(1, navigator.hardwareConcurrency - 1)
    return matchMedia('(pointer: coarse)').matches ? Math.min(2, spare) : spare
  })
  const showdown = await newWorkers(poolSize)
  await navItem(page, 'Watch').click()
  await button(page, 'Watch the game').click()
  await expect(button(page, 'Stop')).toBeVisible()
  const game = await newWorkers(1, showdown)

  // Before the game is ready
  await navItem(page, 'Showdown').click()
  await button(page, 'Change players').click()
  await button(page, 'Run 1,000 games').click()
  await expect(heading(page)).toHaveText('Running 1,000 games')
  await newWorkers(poolSize, game)
  await navItem(page, 'Watch').click()
  await expect(heading(page)).toHaveText('There’s no game to watch')
  await expect(page.getByText('Stopped because another run started.')).toBeVisible()
  await button(page, 'Try again').click()
  await gameReady(page)
  await workersLeft(0)

  await skipToEnd(page)
  await button(page, 'New game, same players').click()
  await expect(button(page, 'Stop')).toBeVisible()
  await workersLeft(1)
  await buttonsWork(page)
  await button(page, 'Stop').click()
  await workersLeft(0)
})

test('going back to a game returns to the same place', async ({page}) => {
  await page.setViewportSize({width: page.viewportSize().width, height: 520})
  await startGame(page)
  await seek(page, 30)
  const before = await look(page)
  await scrollTo(page, 250)
  expect(await scrolled(page)).toBe(250)
  await navItem(page, 'Lab').click()
  await expect(page.getByRole('heading', {name: 'Player Lab'})).toBeVisible()
  await page.goBack()
  await expect(button(page, 'Play')).toBeVisible()
  expect(await scrolled(page)).toBe(250)
  await atTurn(page, 30)
  expect(await look(page)).toEqual(before)
})

test('without a connection, Watch says so and can try again', async ({page, context}) => {
  await page.goto('/')
  await expect(homeHeading(page)).toBeVisible()
  await context.setOffline(true)
  await navItem(page, 'Watch').click()
  await button(page, 'Watch the game').click()
  await expect(page.getByText("Couldn't load the games. Check your connection and try again.")).toBeVisible()
  await buttonsWork(page)
  await context.setOffline(false)
  await button(page, 'Try again').click()
  await gameReady(page)
  // The browser and the site both log the failed downloads, in words that differ between browsers
  problems = problems.filter(p => !/^Failed to load resource|Failed to fetch|Load failed/.test(p))
})

test('a square says what it is when it is pressed', async ({page, isMobile}) => {
  await startGame(page)
  await seek(page, 60)
  const board = page.locator('.table .on-board')
  const press = async (x, y) => {
    const {width} = await board.boundingBox()
    await board[isMobile ? 'tap' : 'click']({position: {x: x * width / 700, y: y * width / 700}})
  }
  const card = page.locator('.card')
  const inside = async () => {
    const [a, b] = [await card.boundingBox(), await board.boundingBox()]
    expect(a.x >= b.x && a.y >= b.y && a.x + a.width <= b.x + b.width && a.y + a.height <= b.y + b.height).toBe(true)
  }
  for (const [name, x, y] of [['Go', 660, 660], ['Mediterranean Ave', 590, 660], ['Jail', 40, 660],
                              ['St. Charles Place', 40, 590], ['Free Parking', 40, 40], ['Illinois Ave', 290, 40],
                              ['Go to Jail', 660, 40], ['Boardwalk', 660, 590]]) {
    await press(x, y)
    await expect(card.locator('b')).toHaveText(name)
    await inside()
  }
  await expect(card).toHaveText(/^Boardwalk(owned by \S+|nobody owns it)/)
  // Again, or in the middle, to put it away
  await press(660, 590)
  await expect(card).toHaveCount(0)
  await press(660, 590)
  await press(350, 350)
  await expect(card).toHaveCount(0)
})

test('reading the log while the game goes on', async ({page}) => {
  await startGame(page)
  await seek(page, 40)
  await openTab(page, 'Full log')
  const list = page.getByRole('tabpanel')
  await expect(entries(page).first()).toContainText(/^40/)
  await list.evaluate(e => { e.scrollTop = 500 })
  await button(page, 'Normal speed').click()
  await button(page, 'Play').click()
  const place = () => list.evaluate(e => {
    const {top} = e.getBoundingClientRect()
    const entry = [...e.querySelectorAll('li')].find(li => li.getBoundingClientRect().top >= top)
    return [e.scrollTop, entry.textContent, entry.getBoundingClientRect().top - top]
  })
  const before = await place()
  expect(before[0]).toBe(500)
  await expect.poll(() => turn(page)).toBeGreaterThan(55)
  expect(await place()).toEqual(before)
  await button(page, 'Back to the latest').click()
  await expect(list).toBeFocused()
  await expect(entries(page).first()).not.toContainText(/^40/)
  expect(await list.evaluate(e => e.scrollTop)).toBe(0)
  await expect(button(page, 'Back to the latest')).toHaveCount(0)
})

test('a game waits to be played for visitors who prefer less motion', async ({page}) => {
  await page.emulateMedia({reducedMotion: 'reduce'})
  await startGame(page)
  await page.waitForTimeout(1000)
  await atTurn(page, 1)
  await button(page, 'Play').click()
  await expect.poll(() => turn(page)).toBeGreaterThan(2)
})

test('Watch can be used with a keyboard', async ({page, isMobile}) => {
  test.skip(isMobile, 'Phones have no keyboard')
  await page.goto('/watch')
  const focused = page.locator(':focus')
  await button(page, 'Watch the game').focus()
  await page.keyboard.press('Enter')
  await expect(focused).toHaveText('Playing the game')
  await gameReady(page)
  await expect(focused).toHaveJSProperty('tagName', 'H1')
  await page.keyboard.press('Tab')
  await page.keyboard.press('ArrowLeft')
  await expect(page.locator('.card b')).toHaveText('Boardwalk')
  await page.keyboard.press('ArrowRight')
  await expect(page.locator('.card b')).toHaveText('Go')
  await page.keyboard.press('Escape')
  await expect(page.locator('.card')).toHaveCount(0)

  await page.keyboard.press('Tab')
  await expect(slider(page)).toBeFocused()
  await page.keyboard.press('Home')
  await atTurn(page, 1)
  await page.keyboard.press('ArrowRight')
  await atTurn(page, 2)
  await expect(page.locator('.table > [role=status]')).toHaveText(/^Turn 2, \S+\. ./)
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Play')
  await page.keyboard.press('Space')
  await expect(focused).toHaveText('Pause')
  await expect(page.locator('.table > [role=status]')).toHaveText('')
  await page.keyboard.press('Space')
  await expect(focused).toHaveText('Play')
  await page.keyboard.press('Tab')
  await page.keyboard.press('Tab')
  await expect(focused).toHaveText('Skip to the end')
  await page.keyboard.press('Enter')
  await expect(focused).toHaveText('Replay')

  // The log is one stop, with arrows to go along its entries
  await tab(page, 'Big moments').focus()
  await page.keyboard.press('ArrowRight')
  await expect(tab(page, 'Full log')).toBeFocused()
  await expect(page.getByRole('tabpanel', {name: 'Full log'})).toBeVisible()
  await page.keyboard.press('Tab')
  await expect(page.getByRole('tabpanel')).toBeFocused()
  for (let i = 0; i < 12; i++) await page.keyboard.press('ArrowDown')
  await expect(entries(page).nth(11).getByRole('button')).toBeFocused()
  await expect(focused).toBeInViewport()
  const chosen = Number(await focused.locator('span').first().textContent())
  await page.keyboard.press('Enter')
  await atTurn(page, chosen)
  await expect(focused.locator('span').first()).toHaveText(String(chosen))
})

// ======= Lab =================================

const editor = page => page.getByRole('textbox', {name: 'Player code'})
const gamesBox = page => page.getByLabel('Games', {exact: true})
const labTitle = page => page.locator('#lab-title')

// Goes by the same things as the editor, which takes Safari on a touch screen for an iPhone
const pressWithCommand = async (page, key) => {
  const apple = await page.evaluate(() => /Mac/.test(navigator.platform) ||
    /Apple Computer/.test(navigator.vendor) && (/Mobile\/\w+/.test(navigator.userAgent) || navigator.maxTouchPoints > 2))
  await page.keyboard.press(`${apple ? 'Meta' : 'Control'}+${key}`)
}

// Like a paste, which the editor takes as it is
const setCode = async (page, code) => {
  await editor(page).focus()
  await pressWithCommand(page, 'a')
  await editor(page).evaluate((element, code) => {
    const clipboardData = new DataTransfer()
    clipboardData.setData('text/plain', code)
    element.dispatchEvent(new ClipboardEvent('paste', {clipboardData, bubbles: true, cancelable: true}))
  }, code)
}

const runLab = async (page, games) => {
  await gamesBox(page).fill(String(games))
  await button(page, 'Run').click()
}

test('the starter player runs in the Lab', async ({page, isMobile}) => {
  await page.goto('/lab')
  await expect(gamesBox(page)).toHaveValue('100')
  await expect(page.getByText("Your code starts fresh every game, so it can't remember anything from one game to the next.")).toBeVisible()
  await runLab(page, 5)
  await expect(page.getByRole('heading', {name: /^Your player won \d+% of the games$/})).toBeVisible({timeout: 60000})
  await expect(button(page, 'Run')).toBeEnabled()
  await expect(page.locator('.side dl').first()).toHaveText(/^Wins\d of 5 \(\d+%\)An even share\d+%Compared with that\d\.\d\dx$/)
  await expect(page.getByText(/an even share$|a bit better$|but not better$/).first()).toBeVisible()
  await expect(bars(page)).toHaveCount(4)
  await expect(bars(page).filter({hasText: 'YouYour player'})).toHaveCount(1)
  await expect(page.getByText('More numbers')).toBeVisible()
  await openSections(page)
  await noSideScroll(page)
  if (!isMobile) {
    // Everything is in view at once, and the page has nothing to scroll
    await expect(editor(page)).toBeVisible()
    await expect(page.getByLabel('Name of opponent 3')).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollHeight - innerHeight)).toBe(0)
  }
})

test('the Lab says what is wrong with the number of games', async ({page, isMobile}) => {
  const most = isMobile ? 2500 : 10000
  const problem = page.getByText(`Enter a number from 1 to ${most.toLocaleString('en-US')}`)
  await page.goto('/lab')
  for (const wrong of ['', String(most + 1)]) {
    await gamesBox(page).fill(wrong)
    await expect(problem).toBeVisible()
    await expect(button(page, 'Run')).toBeDisabled()
    // Gone before the next one, or that could be typed before the page is drawn
    await gamesBox(page).fill(String(most))
    await expect(problem).toHaveCount(0)
    await expect(button(page, 'Run')).toBeEnabled()
  }
})

test('the Lab says what is wrong with the code', async ({page, isMobile}) => {
  await page.goto('/lab')
  await setCode(page, '(ns me)\n\n(defn decide [a b c d]\n  {:action :done}\n')
  await runLab(page, 1)
  await expect(page.getByText(/EOF while reading.* \(line 3\)$/)).toBeVisible({timeout: 60000})

  if (isMobile) await tab(page, 'Code').click()
  await setCode(page, '(defn decide [a b c d]\n  (throw (js/Error. "boom")))')
  await runLab(page, 2)
  await expect(page.getByText('An error ended 2 games: boom (line 2)')).toBeVisible({timeout: 60000})
})

test('code that never ends can be stopped', async ({page}) => {
  await page.goto('/lab')
  await setCode(page, '(defn decide [a b c d] (loop [] (recur)))')
  await runLab(page, 1)
  await expect(labTitle(page)).toHaveText('Running 1 game')
  await expect(labTitle(page)).toBeFocused()
  await gamesBox(page).fill('2')
  await button(page, 'Stop').click()
  await expect(page.getByText('Stopped before the first game finished.')).toBeVisible()
  await expect(button(page, 'Run')).toBeEnabled()
})

test('code in the Lab is kept, until the visitor wants the starter player back', async ({page}) => {
  await page.goto('/lab')
  await setCode(page, ';; mine\n(def x 1)')
  // Right away, which is sooner than it's saved while typing
  await page.reload()
  await expect(editor(page)).toHaveText(/^;; mine/)
  await setCode(page, ';; newer')
  await navItem(page, 'Watch').click()
  await navItem(page, 'Lab').click()
  await expect(editor(page)).toHaveText(/^;; newer/)

  page.once('dialog', dialog => dialog.dismiss())
  await button(page, 'Reset to the starter player').click()
  await expect(editor(page)).toHaveText(/^;; newer/)
  page.once('dialog', dialog => dialog.accept())
  await button(page, 'Reset to the starter player').click()
  await expect(editor(page)).toHaveText(/^\(ns my-custom-player/)
  await page.reload()
  await expect(editor(page)).toHaveText(/^\(ns my-custom-player/)
})

test('selecting all of the code takes the lines out of sight too', async ({page}) => {
  await page.goto('/lab')
  await editor(page).focus()
  // Left to itself, Chrome selects only what's drawn if something is selected already
  await page.keyboard.press('Shift+ArrowRight')
  await pressWithCommand(page, 'a')
  await page.keyboard.type('one')
  await expect(editor(page)).toHaveText('one')
})

test('code in the Lab is kept when a phone ends the page', async ({page}) => {
  // The last a page hears then is that it's hidden
  await page.addInitScript(() =>
    window.addEventListener('pagehide', event => event.stopImmediatePropagation(), true))
  await page.goto('/lab')
  await setCode(page, ';; mine')
  await page.evaluate(() => {
    Object.defineProperty(document, 'visibilityState', {value: 'hidden'})
    document.dispatchEvent(new Event('visibilitychange', {bubbles: true}))
  })
  await page.reload()
  await expect(editor(page)).toHaveText(';; mine')
})

test('the Lab in another tab keeps up with the code', async ({page, context}) => {
  await page.goto('/lab')
  const other = await context.newPage()
  await other.goto('/lab')
  await setCode(page, ';; mine')
  await expect(editor(other)).toHaveText(';; mine')
  await editor(other).focus()
  await pressWithCommand(other, 'a')
  await other.keyboard.press('ArrowRight')
  await other.keyboard.type(' too')
  await expect(editor(page)).toHaveText(';; mine too')
  await page.reload()
  await expect(editor(page)).toHaveText(';; mine too')
})

test('the Lab has tabs on a phone, and the editor survives them', async ({page, isMobile}) => {
  test.skip(!isMobile, 'Wide screens show everything at once')
  await page.goto('/lab')
  await editor(page).focus()
  await pressWithCommand(page, 'a')
  await page.keyboard.type('one')
  await openTab(page, 'Opponents')
  await expect(editor(page)).not.toBeVisible()
  await expect(button(page, 'Run')).toBeInViewport({ratio: 1})
  await page.getByLabel('Name of opponent 1').fill('Bo')
  await strategies(page).first().selectOption({index: 0})
  await openTab(page, 'Code')
  await expect(editor(page)).toHaveText('one')
  await editor(page).focus()
  await pressWithCommand(page, 'z')
  await expect(editor(page)).toHaveText(/^\(ns my-custom-player/)
  await runLab(page, 1)
  await expect(tab(page, 'Results')).toHaveAttribute('aria-selected', 'true')
  await expect(bars(page).filter({hasText: 'Bo'})).toBeVisible({timeout: 60000})
  await expect(button(page, 'Run')).toBeInViewport({ratio: 1})
  await noSideScroll(page)
})
