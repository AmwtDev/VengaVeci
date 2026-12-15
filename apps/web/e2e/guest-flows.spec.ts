import { expect, test } from '@playwright/test';

test('guest browses the neighborhood demo and adds a store to the order', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: /Lo bueno del barrio/ })).toBeVisible();

  await page.getByRole('button', { name: 'Cliente' }).click();
  await expect(page.getByRole('heading', { name: 'Encuentra algo bueno cerca' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'La Esquina de Ana' })).toBeVisible();

  await page.getByRole('button', { name: 'Ver tienda' }).first().click();
  await expect(page.getByRole('button', { name: 'Mi pedido · 1' })).toBeVisible();
});

test('owner demo actions are clearly local and can add a sample product', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Propietario' }).click();
  await expect(page.getByRole('heading', { name: 'Administra tu tienda' })).toBeVisible();

  await page.getByRole('button', { name: '+ Registrar producto' }).click();
  await expect(page.getByText('Producto demo agregado al catálogo')).toBeVisible();
});

test('customer registration redirects to Keycloak with PKCE', async ({ page }) => {
  await page.route('http://127.0.0.1:8080/**', (route) => route.abort());
  const authorizeRequest = page.waitForRequest((request) => {
    const url = new URL(request.url());
    return url.pathname === '/realms/vengaveci/protocol/openid-connect/registrations';
  });

  await page.goto('/');
  await page.getByRole('link', { name: 'Crear cuenta de cliente' }).click();

  const authorize = new URL((await authorizeRequest).url());
  expect(authorize.searchParams.get('client_id')).toBe('web');
  expect(authorize.searchParams.get('redirect_uri')).toBe('http://localhost:5173/auth/callback');
  expect(authorize.searchParams.get('scope')).toBe('openid profile email');
  expect(authorize.searchParams.get('code_challenge_method')).toBe('S256');
  expect(authorize.searchParams.get('state')).toMatch(/^[A-Za-z0-9_-]{32}$/);
  expect(authorize.searchParams.get('code_challenge')).toMatch(/^[A-Za-z0-9_-]{43}$/);
});
