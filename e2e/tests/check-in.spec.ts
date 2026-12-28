import { readFile } from 'node:fs/promises';
import { expect, test } from '@playwright/test';
import { choose, expectAccessible, freshDate, signIn } from './support';

test('a weekly booking can be saved to a calendar and cancelled from any week on', async ({ browser }) => {
  const date = freshDate();
  const title = `Weekly ${Date.now()}`;
  const eva = await signIn(browser, 'eva');
  await choose(eva, 'Atlas', date, '19:00', '19:30');
  await eva.getByLabel('What is it for?').fill(title);
  await eva.getByLabel('Repeat').click();
  await eva.getByRole('option', { name: 'Weekly, 3 weeks' }).click();
  await eva.getByRole('button', { name: 'Book Atlas', exact: true }).click();
  await expect(eva.getByText('3 weeks in a row')).toBeVisible();

  await eva.getByRole('link', { name: 'Bookings', exact: true }).click();
  const weeks = eva.getByRole('row').filter({ hasText: title });
  await expect(weeks).toHaveCount(3);

  const download = eva.waitForEvent('download');
  await weeks.first().getByRole('button', { name: /Add to calendar/ }).click();
  const file = await readFile((await (await download).path())!, 'utf8');
  expect(file).toContain(`SUMMARY:${title}`);
  expect(file).toContain('BEGIN:VEVENT');

  await weeks.nth(1).getByRole('button', { name: /Cancel later weeks too/ }).click();
  await eva.getByRole('dialog').getByRole('button', { name: 'Cancel these weeks' }).click();
  await expect(weeks).toHaveCount(1);
});

test('checking in keeps a booking that is starting now', async ({ browser }) => {
  const max = await signIn(browser, 'max');
  // A booking starting this minute, made through the API with the signed-in token.
  const [request] = await Promise.all([max.waitForRequest('**/api/schedule**'), max.reload()]);
  const authorization = request.headers()['authorization'];
  const resources = await (await max.request.get(request.url(), { headers: { authorization } })).json();
  const start = new Date();
  start.setSeconds(0, 0);
  const title = `Now ${Date.now()}`;
  let booked = false;
  for (const { resource } of resources) {
    const response = await max.request.post('/api/bookings', {
      headers: { authorization },
      data: {
        resourceId: resource.id,
        title,
        startsAt: start.toISOString(),
        endsAt: new Date(start.getTime() + 15 * 60_000).toISOString(),
      },
    });
    if (response.ok()) {
      booked = true;
      break;
    }
  }
  expect(booked, 'one resource is free for the next quarter of an hour').toBe(true);

  await max.reload();
  const banner = max.locator('section.banner').filter({ hasText: title });
  await expect(banner).toBeVisible();
  await expectAccessible(max);
  await banner.getByRole('button', { name: 'Check in' }).click();
  await expect(banner).toHaveCount(0);
  await max.getByRole('link', { name: 'Bookings', exact: true }).click();
  await expect(max.getByRole('row').filter({ hasText: title })).toContainText('Checked in');
});

test('the usage page is for administrators and passes the accessibility checks', async ({ browser }) => {
  const ada = await signIn(browser, 'ada');
  await ada.getByRole('link', { name: 'Usage' }).click();
  await expect(ada.getByRole('table')).toBeVisible();
  await expectAccessible(ada);

  const max = await signIn(browser, 'max');
  await expect(max.getByRole('link', { name: 'Usage' })).toHaveCount(0);
});

test('someone who often forgets is asked whether they are still coming', async ({ browser }) => {
  test.setTimeout(150_000);
  const eva = await signIn(browser, 'eva');
  const ask = eva.locator('section.banner').filter({ hasText: 'Still coming?' });
  // The model learns shortly after the API starts, from the past bookings in the sample data.
  await expect(async () => {
    await eva.reload();
    await expect(ask).toBeVisible({ timeout: 3000 });
  }).toPass({ timeout: 90_000 });
  await expectAccessible(eva);

  const max = await signIn(browser, 'max');
  await Promise.all([max.waitForResponse('**/api/bookings/mine'), max.reload()]);
  await expect(max.locator('section.banner').filter({ hasText: 'Still coming?' })).toHaveCount(0);
});
