import { test, expect } from '@playwright/test';
import { randomUUID } from 'node:crypto';

test.use({
  trace: 'off',
  video: 'off',
  screenshot: 'off',
});

test('administrator can create unit, patient and appointment and prevent double booking', async ({ page }) => {
  const username = process.env.E2E_USERNAME;
  const password = process.env.E2E_PASSWORD;

  if (!username || !password) {
    throw new Error('Playwright credentials are missing');
  }

  const suffix = randomUUID().slice(0, 8);
  const unitName = `Playwright Unit ${suffix}`;
  const lastName = `Test-${suffix}`;

  await page.goto('/');

  await page.getByRole('button', {
    name: 'Sign in with Keycloak',
  }).click();

  await page.locator('#username').fill(username);
  await page.locator('#password').fill(password);
  await page.locator('#kc-login').click();

  await expect(page.locator('.user-role')).toHaveText('ADMIN');

  // Create healthcare unit
  await page.goto('/healthcare-units');

  await page.getByRole('button', {
    name: 'Create healthcare unit',
    exact: true,
  }).click();

  await page.getByPlaceholder('Healthcare unit name').fill(unitName);
  await page.getByPlaceholder('City', { exact: true }).fill('Kalmar');
  await page.getByPlaceholder('Organization code').fill(`PW-${suffix}`);

  const unitResponse = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/healthcare-units' &&
    response.request().method() === 'POST'
  );

  await page.getByRole('button', {
    name: 'Create unit',
    exact: true,
  }).click();

  const createdUnit = await unitResponse;

  expect(createdUnit.status()).toBe(201);

  const unit = await createdUnit.json();

  expect(unit.name).toBe(unitName);
  expect(unit.id).toBeGreaterThan(0);

  await expect(page.getByRole('status'))
    .toContainText('was created successfully');

  await expect(page.getByRole('cell', {
    name: unitName,
    exact: true,
  })).toBeVisible();

  // Create patient
  await page.getByRole('link', {
    name: 'Patients',
    exact: true,
  }).click();

  await page.getByRole('button', {
    name: '+ Add Patient',
    exact: true,
  }).click();

  const form = page.locator('.patient-form');

  await form.getByLabel('First name').fill('Playwright');
  await form.getByLabel('Last name').fill(lastName);
  await form.getByLabel('Birth year').fill('2000');

  await form.locator('select').selectOption(String(unit.id));

  const patientResponse = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/patients' &&
    response.request().method() === 'POST'
  );

  await form.getByRole('button', {
    name: 'Save Patient',
  }).click();

  const createdPatient = await patientResponse;

  expect(createdPatient.status()).toBe(201);

  const patient = await createdPatient.json();

  expect(patient.id).toBeGreaterThan(0);
  expect(patient.firstName).toBe('Playwright');
  expect(patient.lastName).toBe(lastName);
  expect(patient.birthYear).toBe(2000);
  expect(patient.healthcareUnitId).toBe(unit.id);

  await expect(form).toHaveCount(0);

  await page.getByPlaceholder('Search patients by name...')
    .fill(lastName);

  await expect(page.getByRole('row').filter({
    hasText: lastName,
  })).toContainText(unitName);

  // Book appointment
  await page.getByRole('link', {
    name: 'Appointments',
    exact: true,
  }).click();

  const date = new Date(Date.now() + 7 * 86400000)
    .toISOString().slice(0, 10);

  const start = `${date}T10:00`;
  const end = `${date}T10:30`;

  async function openBooking(startTime: string, endTime: string) {
    await page.getByRole('button', {
      name: '+ Book appointment',
      exact: true,
    }).click();

    await page.locator('#appointment-patient').fill(lastName);

    await page.locator('.patient-search-result')
      .filter({ hasText: lastName }).click();

    await expect(page.locator('#appointment-unit'))
      .toHaveValue(String(unit.id));

    await page.locator('#appointment-time').fill(startTime);
    await page.locator('#appointment-end-time').fill(endTime);
  }

  const saveButton = page.getByRole('button', {
    name: 'Save appointment',
    exact: true,
  });

  await openBooking(start, end);

  await expect(page.getByText(
    'No booked start times found for this date.',
    { exact: true }
  )).toBeVisible();

  await expect(saveButton).toBeEnabled();

  const appointmentResponse = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/appointments' &&
    response.request().method() === 'POST'
  );

  await saveButton.click();

  const createdAppointment = await appointmentResponse;

  expect(createdAppointment.status()).toBe(201);

  const appointment = await createdAppointment.json();

  expect(appointment.id).toBeGreaterThan(0);
  expect(appointment.patientId).toBe(patient.id);
  expect(appointment.healthcareUnitId).toBe(unit.id);
  expect(appointment.status).toBe('SCHEDULED');

  await expect(page.locator('.booking-card')).toHaveCount(0);

  await page.locator('#appointment-search').fill(lastName);

  await expect(page.getByRole('row').filter({
    hasText: lastName,
  })).toContainText('Scheduled');

  // Exact duplicate must be blocked by frontend
  await openBooking(start, end);

  await expect(page.getByText(
    'This time is already booked. Please select another time.',
    { exact: true }
  )).toBeVisible();

  await expect(saveButton).toBeDisabled();

  // Overlapping interval must be rejected by backend
  await page.locator('#appointment-time')
    .fill(`${date}T10:15`);

  await page.locator('#appointment-end-time')
    .fill(`${date}T10:45`);

  await expect(saveButton).toBeEnabled();

  const conflictResponse = page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/appointments' &&
    response.request().method() === 'POST'
  );

  await saveButton.click();

  expect((await conflictResponse).status()).toBe(409);

  await expect(page.locator('.booking-card')
    .getByRole('alert')).toBeVisible();

});
