const {test, expect} = require('@playwright/test')

// main may be what scrolls, not the page
const noSideScroll = async p => expect(await p.evaluate(() =>
  ['html', 'body', '#app', 'main'].map(s => document.querySelector(s))
    .filter(e => e && e.scrollWidth > e.clientWidth).map(e => e.tagName))).toEqual([])

// How far down a screen has been scrolled. On phones main scrolls, on wide screens the page.
const scrolled = page => page.evaluate(() => window.scrollY + document.querySelector('main').scrollTop)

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
  await expect(page.getByRole('heading', {name: 'The strategies'})).toBeVisible()
  await noSideScroll(page)
  await page.getByRole('link', {name: 'Start a showdown'}).click()
  await expect(page).toHaveURL(/\/showdown$/)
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
  await page.keyboard.press('Enter')
  await expect(page).toHaveURL('/showdown')
  await expect(page.getByRole('heading', {name: 'Setup Game'})).toBeVisible()
  // The next stop is on the new screen, not back at the top of the page
  await page.keyboard.press('Tab')
  await expect(page.locator('main :focus')).toBeVisible()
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
