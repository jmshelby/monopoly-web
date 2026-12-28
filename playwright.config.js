const {defineConfig} = require('@playwright/test')

const port = process.env.E2E_PORT || 18527
const phone = {viewport: {width: 390, height: 844}, hasTouch: true, isMobile: true}

module.exports = defineConfig({
  testDir: 'e2e',
  // Runs of many games take a while
  timeout: 300000,
  use: {baseURL: `http://localhost:${port}`, screenshot: 'only-on-failure'},
  webServer: {
    command: `node e2e/server.js ${port}`,
    url: `http://localhost:${port}`
  },
  projects: [
    {name: 'phone', use: {browserName: 'chromium', ...phone}},
    {name: 'desktop', use: {browserName: 'chromium', viewport: {width: 1440, height: 900}}},
    // Safari's engine, which is only installed on GitHub
    ...(process.env.CI ? [{name: 'iphone', use: {browserName: 'webkit', ...phone}}] : [])
  ]
})
