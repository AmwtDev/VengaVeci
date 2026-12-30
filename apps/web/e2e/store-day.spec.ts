import { expect, test } from '@playwright/test';
import { goTo, signIn } from './support.ts';
import { loadUsers } from './users.ts';

const users = loadUsers();
const product = `Bolón de verde E2E ${users.owner.username.slice(-8)}`;

test.describe.configure({ mode: 'serial' });

test('la dueña pone un producto a la venta, recibe mercadería y cobra una venta', async ({ page }) => {
  await signIn(page, users.owner);

  // Catálogo: un producto propio con su precio, puesto a la venta.
  await goTo(page, 'Catálogo');
  await page.getByRole('button', { name: /Agregar (producto|el primero)/ }).first().click();
  await page.getByRole('tab', { name: 'Producto propio' }).click();
  await page.getByLabel('Nombre').fill(product);
  await page.locator('#add-price').fill('1.25');
  await page.getByRole('button', { name: 'Guardar borrador' }).click();
  const tile = page.locator('article.product-tile', { hasText: product });
  await expect(tile).toContainText('$1,25');
  await tile.getByRole('button', { name: 'Poner a la venta' }).click();
  await expect(tile.getByRole('button', { name: 'Quitar de venta' })).toBeVisible();

  // Bodega: entran 10 unidades.
  await goTo(page, 'Bodega');
  await page.getByRole('button', { name: 'Recibir mercadería' }).click();
  const dialog = page.getByRole('dialog', { name: 'Recibir mercadería' });
  await dialog.getByRole('combobox', { name: 'Producto' }).selectOption({ label: product });
  await dialog.getByRole('textbox', { name: 'Cantidad' }).fill('10');
  await dialog.getByRole('textbox', { name: 'Costo por unidad' }).fill('0.80');
  await dialog.getByRole('button', { name: 'Registrar ingreso' }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByRole('row', { name: new RegExp(product) })).toContainText('10');

  // Caja: dos unidades, paga con $5.
  await goTo(page, 'Caja');
  const add = page.getByRole('button', { name: new RegExp(`^Agregar ${product}`) });
  await expect(add).toContainText('Quedan 10');
  await add.click();
  await add.click();
  await page.getByLabel('Recibido en efectivo').fill('5');
  await expect(page.getByLabel('Nota de venta')).toContainText('Vuelto $2,50');
  await page.getByRole('button', { name: /^Cobrar/ }).click();
  await expect(page.getByRole('status').filter({ hasText: '¡Venta registrada!' })).toContainText('Total $2,50');
  await page.getByRole('button', { name: 'Siguiente cliente' }).click();

  // Ventas: la venta aparece; Bodega: el evento de la venta descontó el stock.
  await goTo(page, 'Ventas');
  await expect(page.getByRole('button', { name: /\$2,50/ }).first()).toBeVisible();
  await goTo(page, 'Bodega');
  await expect(async () => {
    await page.reload();
    await expect(page.getByRole('row', { name: new RegExp(product) })).toContainText('8', { timeout: 2_000 });
  }).toPass({ timeout: 30_000 });
});

test('el cajero solo ve caja, ventas, bodega y mermas, y vende lo de su tienda', async ({ page }) => {
  await signIn(page, users.cashier);
  await expect(page).toHaveURL(/\/caja$/);
  const menu = page.getByRole('navigation').first();
  for (const allowed of ['Caja', 'Ventas', 'Bodega', 'Mermas']) {
    await expect(menu.getByRole('link', { name: allowed, exact: true })).toBeVisible();
  }
  for (const hidden of ['Inicio', 'Catálogo', 'Gastos', 'Mi tienda']) {
    await expect(menu.getByRole('link', { name: hidden, exact: true })).toHaveCount(0);
  }
  await expect(page.getByRole('button', { name: new RegExp(`^Agregar ${product}`) })).toContainText('Quedan 8');
});
