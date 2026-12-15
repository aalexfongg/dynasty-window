import { test, type Page } from '@playwright/test'
import { mockApi } from './mockApi.ts'

// Captures the README and PR screenshots into docs/screenshots. Not part of the smoke suite:
// run with `npm run screenshots`.
test.skip(!process.env.SCREENSHOTS, 'Set SCREENSHOTS=1 to capture screenshots')
test.use({ deviceScaleFactor: 2 })

const OUT = '../docs/screenshots'
const PHONE = { width: 390, height: 844 }

async function openProjector(page: Page) {
  await page.goto('/')
  await page.getByLabel('Sleeper username').fill('manager1')
  await page.getByRole('button', { name: 'Find leagues' }).click()
  await page.getByRole('link', { name: /Fixture Dynasty League/ }).click()
  await page.locator('.recharts-line').first().waitFor()
  await page.waitForTimeout(1200) // let the lines finish drawing in
}

test('desktop', async ({ page }) => {
  await mockApi(page, { extraLeagues: true })
  await page.setViewportSize({ width: 1280, height: 860 })
  await page.goto('/')
  await page.getByLabel('Sleeper username').fill('manager1')
  await page.getByRole('button', { name: 'Find leagues' }).click()
  await page.getByRole('link', { name: /Office Redraft/ }).waitFor()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/picker-desktop.png` })

  await page.getByRole('link', { name: /Fixture Dynasty League/ }).click()
  await page.locator('.recharts-line').first().waitFor()
  await page.waitForTimeout(1200)
  await page.getByRole('button', { name: 'Team 8', exact: true }).hover()
  await page.waitForTimeout(1500)
  await page.screenshot({ path: `${OUT}/projector-desktop.png`, fullPage: true })

  await page.getByRole('button', { name: 'Rank', exact: true }).click()
  await page.waitForTimeout(1200)
  await page.locator('.chart-card').screenshot({ path: `${OUT}/chart-rank-desktop.png` })

  await page.getByRole('button', { name: 'See lineup' }).click()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/team-panel-desktop.png` })
})

test('phone', async ({ page }) => {
  await mockApi(page, { extraLeagues: true })
  await page.setViewportSize(PHONE)
  await openProjector(page)
  await page.screenshot({ path: `${OUT}/projector-phone.png` })
  await page.locator('.standings').scrollIntoViewIfNeeded()
  await page.waitForTimeout(300)
  await page.screenshot({ path: `${OUT}/standings-phone.png` })
  await page.getByRole('button', { name: 'See lineup' }).click()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/team-sheet-phone.png` })
})

test('trades desktop', async ({ page }) => {
  await mockApi(page)
  await page.setViewportSize({ width: 1280, height: 900 })
  await openProjector(page)
  await page.getByRole('link', { name: 'Trade ideas' }).click()
  await page.getByRole('article').first().waitFor()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/trades-desktop.png` })
})

test('trades phone', async ({ page }) => {
  await mockApi(page)
  await page.setViewportSize(PHONE)
  await openProjector(page)
  await page.getByRole('link', { name: 'Trade ideas' }).click()
  await page.getByRole('article').first().waitFor()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/trades-phone.png` })
  await page.getByRole('article').first().getByText('More detail').click()
  await page.addStyleTag({ content: '.app-header { position: static !important; }' })
  await page.getByRole('article').first().scrollIntoViewIfNeeded()
  await page.waitForTimeout(300)
  await page.getByRole('article').first().screenshot({ path: `${OUT}/trade-card-phone.png` })
})

test('phone degraded', async ({ page }) => {
  await mockApi(page, { degraded: true })
  await page.setViewportSize(PHONE)
  await openProjector(page)
  await page.screenshot({ path: `${OUT}/notices-phone.png` })
})

test('phone loading', async ({ page }) => {
  await mockApi(page, { delayMs: 60_000 })
  await page.setViewportSize(PHONE)
  await page.goto('/leagues/1354612949834035200')
  await page.waitForTimeout(800)
  await page.screenshot({ path: `${OUT}/skeleton-phone.png` })
})

test('assistant desktop', async ({ page }) => {
  await mockApi(page, { assistant: true })
  await page.setViewportSize({ width: 1280, height: 860 })
  await openProjector(page)
  await page.getByRole('button', { name: /Ask the assistant/ }).click()
  await page.getByLabel('Ask the assistant').fill('Who should I trade Rhamondre Stevenson to?')
  await page.getByRole('button', { name: 'Ask', exact: true }).click()
  await page.getByText(/Cost of this answer/).waitFor()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/assistant-desktop.png` })
})

test('assistant phone', async ({ page }) => {
  await mockApi(page, { assistant: true })
  await page.setViewportSize(PHONE)
  await openProjector(page)
  await page.getByRole('button', { name: /Ask the assistant/ }).click()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/assistant-empty-phone.png` })
  await page.getByLabel('Ask the assistant').fill('Who should I trade Rhamondre Stevenson to?')
  await page.getByRole('button', { name: 'Ask', exact: true }).click()
  await page.getByText(/Cost of this answer/).waitFor()
  await page.waitForTimeout(600)
  await page.screenshot({ path: `${OUT}/assistant-phone.png` })
})
