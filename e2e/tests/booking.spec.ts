import { expect, test } from '@playwright/test';
import { choose, expectAccessible, freshDate, signIn } from './support';

test('two people after the same slot: the second is told it has gone', async ({ browser }) => {
  const date = freshDate();
  const eva = await signIn(browser, 'eva');
  const max = await signIn(browser, 'max');
  await choose(eva, 'Atlas', date);
  await choose(max, 'Atlas', date);
  await expect(max.getByText('Nothing booked yet.')).toBeVisible();

  await eva.getByLabel('What is it for?').fill('Design review');
  await eva.getByRole('button', { name: 'Book Atlas', exact: true }).click();
  await expect(eva.getByText('Booked Atlas, 10:00 to 11:00.')).toBeVisible();

  // Max's screen still shows the slot as free, so only the server can refuse.
  await max.getByLabel('What is it for?').fill('Stand-up');
  await max.getByRole('button', { name: 'Book Atlas', exact: true }).click();
  await expect(max.getByRole('alert').filter({ hasText: 'just been booked' })).toBeVisible();
  await expect(max.getByText('Busy 10:00 to 11:00, booked by Eva Martin')).toBeVisible();
  await expect(max.getByLabel('What is it for?')).toHaveValue('Stand-up');
});

test('a manager can free a slot that someone else booked', async ({ browser }) => {
  const date = freshDate();
  const eva = await signIn(browser, 'eva');
  await choose(eva, 'Borealis', date);
  await eva.getByLabel('What is it for?').fill('Interview');
  await eva.getByRole('button', { name: 'Book Borealis', exact: true }).click();
  await expect(eva.getByText('Booked Borealis')).toBeVisible();

  const max = await signIn(browser, 'max');
  await choose(max, 'Borealis', date);
  await max.getByRole('button', { name: 'Cancel booking at 10:00' }).click();
  await max.getByRole('dialog').getByRole('button', { name: 'Cancel booking' }).click();

  await expect(max.getByText('Nothing booked yet.')).toBeVisible();
  await expect(max.getByText('Free 10:00 to 11:00').first()).toBeVisible();
});

test('an employee sees no admin screens and the API refuses them', async ({ browser }) => {
  const eva = await signIn(browser, 'eva');
  await expect(eva.getByRole('link', { name: 'Resources' })).toHaveCount(0);
  await eva.goto('/admin/resources');
  await expect(eva.getByRole('heading', { name: 'Find a room or equipment' })).toBeVisible();

  const [request] = await Promise.all([eva.waitForRequest('**/api/schedule**'), eva.reload()]);
  const authorization = request.headers()['authorization'];
  for (const path of ['/api/admin/resources', '/api/admin/audit', '/api/manage/bookings']) {
    const response = await eva.request.get(path, { headers: { authorization } });
    expect(response.status(), path).toBe(403);
  }
});

test('an administrator manages resources and every change is in the audit log', async ({
  browser,
}) => {
  const name = `Studio ${Date.now()}`;
  const ada = await signIn(browser, 'ada');
  await ada.getByRole('link', { name: 'Resources' }).click();
  await ada.getByRole('link', { name: 'Add resource' }).click();
  await ada.getByLabel('Name', { exact: true }).fill(name);
  await ada.getByLabel('Location').fill('Floor 5');
  await ada.getByRole('button', { name: 'Save resource' }).click();
  await expect(ada.getByRole('link', { name })).toBeVisible();

  await ada.getByRole('link', { name }).click();
  await ada.getByRole('checkbox', { name: 'Can be booked' }).uncheck();
  await ada.getByRole('button', { name: 'Save resource' }).click();
  await expect(ada.getByRole('row').filter({ hasText: name })).toContainText('Deactivated');

  await ada.getByRole('link', { name: 'Audit log' }).click();
  await ada.getByLabel('Person').fill('Ada');
  await expect(ada.getByRole('row').filter({ hasText: name })).toHaveCount(2);
});

test('signing out ends the session', async ({ browser }) => {
  const eva = await signIn(browser, 'eva');
  await eva.getByRole('button', { name: 'Sign out' }).click();
  await expect(eva.getByLabel('Username or email')).toBeVisible();
});

for (const scheme of ['Light', 'Dark']) {
  test(`every screen passes automated accessibility checks, ${scheme}`, async ({ browser }) => {
    const ada = await signIn(browser, 'ada');
    if (scheme === 'Dark') {
      await ada.getByRole('button', { name: 'Dark theme' }).click();
    }
    await choose(ada, 'Atlas', freshDate());
    await expectAccessible(ada);
    for (const [link, heading] of [
      ['Bookings', 'My bookings'],
      ['Resources', 'Resources'],
      ['Audit log', 'Audit log'],
    ]) {
      await ada.getByRole('link', { name: link, exact: true }).click();
      await expect(ada.getByRole('heading', { name: heading })).toBeFocused();
      await expect(ada.getByRole('progressbar')).toHaveCount(0);
      await expectAccessible(ada);
    }
    await ada.getByRole('link', { name: 'Resources', exact: true }).click();
    await ada.getByRole('link', { name: 'Add resource' }).click();
    await expect(ada.getByRole('heading', { name: 'Add resource' })).toBeVisible();
    await expectAccessible(ada);
  });
}

test('an answer that arrives after the panel closed is still reported', async ({ browser }) => {
  const eva = await signIn(browser, 'eva');
  await choose(eva, 'Cedar', freshDate());
  await eva.route('**/api/bookings', async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 1500));
    await route.continue();
  });

  await eva.getByLabel('What is it for?').fill('Retrospective');
  await eva.getByRole('button', { name: 'Book Cedar', exact: true }).click();
  await eva.getByRole('button', { name: 'Close panel' }).click();

  await expect(eva.getByText('Booked Cedar, 10:00 to 11:00.')).toBeVisible();
  await expect(eva.getByText('Busy 10:00 to 11:00, booked by you')).toBeVisible();
});

test('what you were booking survives a trip through sign-in', async ({ browser }) => {
  const date = freshDate();
  const eva = await signIn(browser, 'eva');
  await choose(eva, 'Summit', date, '14:00', '15:30');
  await eva.getByLabel('What is it for?').fill('Half typed');

  // A reload goes back through Keycloak, as an ended session does.
  await eva.reload();

  await expect(eva.getByRole('heading', { name: 'Summit', level: 2 })).toBeVisible();
  await expect(eva.getByLabel('Date', { exact: true })).toHaveValue(date);
  await expect(eva.getByLabel('From', { exact: true })).toHaveValue('14:00');
  await expect(eva.getByLabel('What is it for?')).toHaveValue('Half typed');
});
