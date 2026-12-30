import { expect, type Page } from '@playwright/test';
import type { TestUser } from './users.ts';

/** Signs in the way a person does: the landing page, then Keycloak's own form, back to the app. */
export async function signIn(page: Page, user: TestUser): Promise<void> {
  await page.goto('/');
  await page.getByRole('link', { name: 'Entrar a mi tienda' }).click();
  await page.locator('#username').fill(user.username);
  await page.locator('#password').fill(user.password);
  await page.locator('#kc-login').click();
  await expect(page.getByRole('navigation').first()).toBeVisible();
}

export async function goTo(page: Page, label: string): Promise<void> {
  await page.getByRole('navigation').first().getByRole('link', { name: label, exact: true }).click();
}
