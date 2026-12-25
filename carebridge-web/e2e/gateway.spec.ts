import { test, expect } from '@playwright/test';

test('gateway and frontend are available', async ({ page, request }) => {
  const health = await request.get('/gateway/health');

  expect(health.status()).toBe(200);
  expect(await health.json()).toMatchObject({
    status: 'UP',
    service: 'carebridge-gateway',
  });

  const response = await page.goto('/');

  expect(response?.ok()).toBeTruthy();
  await expect(page.locator('body')).toBeVisible();
});

test('anonymous users cannot access protected APIs', async ({ request }) => {
  for (const path of [
    '/api/patients',
    '/api/appointments',
    '/api/healthcare-units',
    '/api/audit/events',
  ]) {
    const response = await request.get(path);
    expect(response.status(), path).toBe(401);
  }
});
