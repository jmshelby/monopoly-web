const {test, expect} = require('@playwright/test')

// main may be what scrolls, not the page
const noSideScroll = async p => expect(await p.evaluate(() =>
  ['html', 'body', '#app', 'main'].map(s => document.querySelector(s))
    .filter(e => e && e.scrollWidth > e.clientWidth).map(e => e.tagName))).toEqual([])

// How far down a screen has been scrolled. On phones main scrolls, on wide screens the page.
const scrolled = page => page.evaluate(() => window.scrollY + document.querySelector('main').scrollTop)

const scrollTo = (page, top) => page.evaluate(top => {
  window.scrollTo(0, top)
  document.querySelector('main').scrollTop = top
}, top)

const navItem = (page, name) =>
  page.getByRole('navigation').getByRole('link', {name, exact: true})

// The navigation item marked as the current screen, or none for home
const expectCurrent = async (page, name) => {
  await expect(page.getByRole('navigation').getByRole('link')).toHaveText(['Showdown', 'Watch', 'Lab'])
  await expect(page.locator('nav [aria-current=page]')).toHaveText(name ? [name] : [])
}

const homeHeading = page =>
  page.getByRole('heading', {name: 'Which Monopoly strategy wins the most?'})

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
  for (const [name, address] of [['Watch one game', '/watch'],
                                 ['Watch a game', '/watch'],
                                 ['Open the Player Lab', '/lab']]) {
    await page.goto('/')
    await page.getByRole('link', {name}).click()
    await expect(page).toHaveURL(address)
  }
})

test('a new screen starts at its top', async ({page}) => {
  await page.goto('/')
  await page.getByRole('link', {name: 'Open the Player Lab'}).scrollIntoViewIfNeeded()
  expect(await scrolled(page)).toBeGreaterThan(0)
  await page.getByRole('link', {name: 'Open the Player Lab'}).click()
  await expect(page.getByRole('heading', {name: 'Player Logic Editor'})).toBeVisible()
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
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await scrollTo(page, 90)

  // Home again, but as a new stop
  await page.getByRole('link', {name: 'Monopolyistics'}).click()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await scrollTo(page, 300)

  await page.goBack()
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(90)
  await page.goBack()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(700)
  await page.goForward()
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(90)

  // Phones often load a page again when the visitor returns to it
  await page.reload()
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(90)
  await page.goForward()
  await expect(homeHeading(page)).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(300)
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
    ['/setup', 'Showdown', 'Setup Game'],
    ['/bulk-sim', 'Showdown', 'Bulk Game Simulation'],
    ['/single-game', 'Watch', 'Single Game Play'],
    ['/player-lab', 'Lab', 'Player Logic Editor']]) {
    await page.goto(address)
    await expect(page.getByRole('heading', {name: heading})).toBeVisible()
    await expectCurrent(page, item)
  }
  // From an old run screen, back to the setup screen it belongs to
  for (const [address, setup] of [['/bulk-sim', '/showdown'], ['/single-game', '/watch']]) {
    await page.goto(address)
    await page.getByRole('button', {name: 'Back to Setup'}).click()
    await expect(page).toHaveURL(setup)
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
  for (const address of ['/', '/showdown', '/watch', '/lab', '/bulk-sim', '/single-game']) {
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
    await page.evaluate(() => {
      const sizes = [...document.querySelectorAll('#app, #app *:not(svg, svg *)')]
        .map(e => [e, parseFloat(getComputedStyle(e).fontSize)])
      for (const [e, size] of sizes) e.style.fontSize = `${size * 2}px`
    })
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

test('nothing stays in the way in a short window', async ({page}) => {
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

test('nothing moves by itself for visitors who prefer that', async ({page}) => {
  await page.emulateMedia({reducedMotion: 'reduce'})
  for (const address of ['/', '/showdown']) {
    await page.goto(address)
    await expect(page.locator('main a, main button').first()).toBeVisible()
    expect(await page.locator('body *').evaluateAll(all =>
      all.filter(e => parseFloat(getComputedStyle(e).transitionDuration)).map(e => e.outerHTML))).toEqual([])
  }
})

test('buttons on the old screens keep their old look', async ({page, isMobile}) => {
  await page.goto('/single-game')
  const button = page.getByRole('button', {name: 'Back to Setup'})
  await expect(button).toHaveCSS('border-radius', '0px')
  await expect(button).toHaveCSS('line-height', 'normal')
  if (!isMobile) {
    await button.hover()
    await expect(button).toHaveCSS('background-color', 'rgb(26, 26, 46)')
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
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  // The next stop is on the new screen, not back at the top of the page
  await page.keyboard.press('Tab')
  await expect(page.locator('main :focus')).toBeVisible()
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
  // Also with the focus on the navigation, which is outside of what scrolls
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
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  await expect.poll(() => scrolled(page)).toBe(0)
  await page.keyboard.press('PageDown')
  await expect.poll(() => scrolled(page)).toBeGreaterThan(0)
})

test('the old setup screen leads to a finished showdown', async ({page}) => {
  await page.goto('/showdown')
  await page.getByRole('combobox').first().selectOption('shark')
  await page.getByRole('button', {name: 'Run Simulation!'}).click()
  await expect(page).toHaveURL('/bulk-sim')
  await expect(page.getByRole('heading', {name: 'Bulk Game Simulation'})).toBeVisible()
  await expectCurrent(page, 'Showdown')
  await page.getByRole('combobox').selectOption('50')
  await page.getByRole('button', {name: 'Start Simulation'}).click()
  await expect(page.getByText(/Completed \d+ \/ 50 games/)).toBeVisible({timeout: 30000})
  await expect(page.getByRole('button', {name: 'Start Simulation'})).toBeVisible({timeout: 240000})
  await expect(page.getByText('Total Games: 50')).toBeVisible()
  await noSideScroll(page)
  await page.getByRole('button', {name: 'Back to Setup'}).click()
  await expect(page).toHaveURL('/showdown')
})

test('the old setup screen leads to a finished single game', async ({page}) => {
  await page.goto('/watch')
  await page.getByRole('button', {name: 'Play!'}).click()
  await expect(page).toHaveURL('/single-game')
  await expectCurrent(page, 'Watch')
  await page.getByRole('button', {name: 'Play Game'}).click()
  await expect(page.getByText('GAME OVERVIEW')).toBeVisible({timeout: 60000})
  await noSideScroll(page)
  await page.getByRole('button', {name: 'Back to Setup'}).click()
  await expect(page).toHaveURL('/watch')
  await expect(page.getByRole('button', {name: 'Play!'})).toBeVisible()
})

test('the old Lab still runs code', async ({page}) => {
  await page.goto('/lab')
  await page.getByLabel('Games:').fill('2')
  await page.getByRole('button', {name: 'Run Simulation'}).click()
  await expect(page.getByText(/Win Rate: \d \/ 2/)).toBeVisible({timeout: 60000})
  await expect(page.getByRole('button', {name: 'Run Simulation'})).toBeVisible()
  await noSideScroll(page)
  await page.getByRole('button', {name: 'Back'}).click()
  await expect(homeHeading(page)).toBeVisible()
})
