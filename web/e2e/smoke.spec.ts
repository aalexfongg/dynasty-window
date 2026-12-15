import { expect, test } from '@playwright/test'
import { mockApi } from './mockApi.ts'

test.beforeEach(async ({ page }) => {
  await mockApi(page)
})

test('picks a league and sees the window projection', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Sleeper username').fill('manager1')
  await page.getByRole('button', { name: 'Find leagues' }).click()

  await page.getByRole('link', { name: /Fixture Dynasty League/ }).click()
  await expect(page).toHaveURL(/\/leagues\/1354612949834035200\?user=/)
  await expect(page.getByRole('heading', { level: 1, name: 'Fixture Dynasty League' })).toBeVisible()

  // Hero card for manager1's team, with its label and reasons.
  const hero = page.getByRole('region', { name: 'Team 1' })
  await expect(hero.getByText('Retool', { exact: true })).toBeVisible()
  await expect(hero.getByText(/Projected 9th of 12/)).toBeVisible()

  // Chart renders one line per team.
  await expect(page.locator('.recharts-line')).toHaveCount(12)

  // Opening a team shows its lineup in the sheet.
  await page.getByRole('button', { name: 'See lineup' }).click()
  const sheet = page.getByRole('dialog')
  await expect(sheet.getByRole('heading', { name: /Optimal lineup/ })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(sheet).toBeHidden()

  await expect(page.getByRole('link', { name: 'FantasyCalc' })).toBeVisible()
})

test('goes from the projector to win-win trade ideas and filters them', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Sleeper username').fill('manager1')
  await page.getByRole('button', { name: 'Find leagues' }).click()
  await page.getByRole('link', { name: /Fixture Dynasty League/ }).click()

  await page.getByRole('link', { name: 'Trade ideas' }).click()
  await expect(page).toHaveURL(/\/leagues\/1354612949834035200\/trades\?user=/)
  await expect(page.getByRole('heading', { level: 2, name: 'Trade ideas' })).toBeVisible()
  await expect(page.getByRole('list', { name: 'Your depth by position' })).toBeVisible()
  const cards = page.getByRole('article')
  expect(await cards.count()).toBeGreaterThan(0)
  await expect(cards.first().getByText('Your window')).toBeVisible()

  await page.getByRole('group', { name: 'Position' }).getByRole('button', { name: 'QB' }).click()
  for (const card of await cards.all()) await expect(card.locator('.slot', { hasText: 'QB' }).first()).toBeVisible()
})

test('remembers the last username', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Sleeper username').fill('manager1')
  await page.getByRole('button', { name: 'Find leagues' }).click()
  await expect(page.getByRole('link', { name: /Fixture Dynasty League/ })).toBeVisible()

  await page.reload()
  await expect(page.getByLabel('Sleeper username')).toHaveValue('manager1')
  await expect(page.getByRole('link', { name: /Fixture Dynasty League/ })).toBeVisible()
})

test('explains an unknown username inline', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Sleeper username').fill('nobody_here')
  await page.getByRole('button', { name: 'Find leagues' }).click()
  await expect(page.getByRole('alert')).toContainText('No Sleeper user named')
})
