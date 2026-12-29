import { test, expect } from '@playwright/test';

test.use({
  trace: 'off',
  video: 'off',
  screenshot: 'off',
});

test('administrator can sign in and sign out', async ({ page }) => {
  const username = process.env.E2E_USERNAME;
  const password = process.env.E2E_PASSWORD;

  if (!username || !password) {
    throw new Error('Playwright credentials are missing');
  }

  await page.goto('/');

  await page.getByRole('button', {
    name: 'Sign in with Keycloak',
  }).click();

  await page.locator('#username').fill(username);
  await page.locator('#password').fill(password);
  await page.locator('#kc-login').click();

  await expect(page.locator('.sidebar-footer strong'))
    .toHaveText(username);

  await expect(page.locator('.user-role'))
    .toHaveText('ADMIN');

  await page.getByRole('link', {
    name: 'Patients',
    exact: true,
  }).click();

  await expect(page).toHaveURL(/\/patients$/);

  await page.getByRole('button', {
    name: 'Log out',
    exact: true,
  }).click();

  await expect(page.getByRole('button', {
    name: 'Sign in with Keycloak',
  })).toBeVisible();

  await page.goto('/patients');

  await expect(page.getByRole('button', {
    name: 'Sign in with Keycloak',
  })).toBeVisible();

  await expect(page.locator('.sidebar')).toHaveCount(0);
});
