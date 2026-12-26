import AxeBuilder from '@axe-core/playwright';
import { Browser, expect, Page } from '@playwright/test';

export type User = 'eva' | 'max' | 'ada';

/** Signs in through the real Keycloak login page, in a browser context of its own. */
export async function signIn(browser: Browser, user: User): Promise<Page> {
  const page = await (await browser.newContext()).newPage();
  await page.goto('/');
  await page.getByLabel('Username or email').fill(user);
  await page.getByLabel('Password', { exact: true }).fill('demo1234');
  await page.getByRole('button', { name: 'Sign In' }).click();
  await expect(page.getByRole('heading', { name: 'Find a room or equipment' })).toBeVisible();
  return page;
}

/** A day within the year you can book ahead, past the sample data and unlikely to repeat between runs. */
export function freshDate(): string {
  const day = new Date(Date.now() + (30 + Math.floor(Math.random() * 330)) * 86_400_000);
  return day.toISOString().slice(0, 10);
}

/** Opens one resource's panel with the date and time filled in. */
export async function choose(page: Page, resource: string, date: string, from = '10:00', to = '11:00') {
  await page.getByLabel('Date', { exact: true }).fill(date);
  await page.getByLabel('From', { exact: true }).fill(from);
  await page.getByLabel('To', { exact: true }).fill(to);
  await page.getByRole('button', { name: `View and book ${resource}` }).click();
  await expect(page.getByRole('heading', { name: resource, level: 2 })).toBeFocused();
}

export async function expectAccessible(page: Page) {
  const { violations } = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(' ')}`)).toEqual([]);
}
