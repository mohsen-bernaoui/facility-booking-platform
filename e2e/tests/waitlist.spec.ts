import { expect, test } from '@playwright/test';
import { choose, expectAccessible, freshDate, signIn } from './support';

test('a cancelled booking goes to whoever is waiting for it', async ({ browser }) => {
  const date = freshDate();
  const title = `Retro ${Date.now()}`;
  const max = await signIn(browser, 'max');
  await choose(max, 'Atlas', date, '14:00', '15:00');
  await max.getByLabel('What is it for?').fill('Held for the board');
  await max.getByRole('button', { name: 'Book Atlas', exact: true }).click();
  await expect(max.getByText('Booked Atlas, 14:00 to 15:00.')).toBeVisible();

  const eva = await signIn(browser, 'eva');
  await choose(eva, 'Atlas', date, '14:00', '15:00');
  await eva.getByLabel('What is it for?').fill(title);
  await eva.getByRole('button', { name: 'Join the waiting list' }).click();
  await expect(eva.getByText('You are on the waiting list for Atlas.')).toBeVisible();
  await expectAccessible(eva);

  await eva.getByRole('link', { name: 'Bookings', exact: true }).click();
  const list = eva.getByRole('region', { name: 'Waiting list' });
  await expect(list.getByRole('listitem').filter({ hasText: title })).toBeVisible();
  await expectAccessible(eva);

  await max.getByRole('button', { name: 'Cancel booking at 14:00' }).click();
  await max.getByRole('dialog').getByRole('button', { name: 'Cancel booking' }).click();
  await expect(max.getByText('Booking cancelled.')).toBeVisible();

  await eva.reload();
  await expect(eva.getByRole('row').filter({ hasText: title })).toBeVisible();
  await expect(list.getByRole('listitem').filter({ hasText: title })).toHaveCount(0);
});
