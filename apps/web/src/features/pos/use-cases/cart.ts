import { lineTotalCents, toApiQuantity, type Milli } from '../../../shared/lib/quantity.ts';
import type { RecordSale } from '../models/sales.ts';

/** The cash register's note of sale ("nota de venta"). Pure functions so the rules are tested without a browser. */
export type CartLine = {
  productId: string;
  name: string;
  unitShort: string;
  decimals: boolean;
  unitPriceCents: number;
  quantity: Milli;
};

export const MAX_LINES = 50;
export const MAX_QUANTITY: Milli = 10_000_000; // 10,000 per line, the POS Sales limit

export type CartProduct = { productId: string; name: string; priceCents: number; unitShort: string; decimals: boolean };

export function addProduct(cart: ReadonlyArray<CartLine>, product: CartProduct, quantity: Milli = 1000): CartLine[] {
  const existing = cart.find((line) => line.productId === product.productId);
  if (existing) return setQuantity(cart, product.productId, existing.quantity + quantity);
  if (cart.length >= MAX_LINES) return [...cart];
  return [...cart, {
    productId: product.productId,
    name: product.name,
    unitShort: product.unitShort,
    decimals: product.decimals,
    unitPriceCents: product.priceCents,
    quantity: Math.min(quantity, MAX_QUANTITY),
  }];
}

export function setQuantity(cart: ReadonlyArray<CartLine>, productId: string, quantity: Milli): CartLine[] {
  if (quantity <= 0) return removeLine(cart, productId);
  return cart.map((line) => line.productId === productId ? { ...line, quantity: Math.min(quantity, MAX_QUANTITY) } : line);
}

export function removeLine(cart: ReadonlyArray<CartLine>, productId: string): CartLine[] {
  return cart.filter((line) => line.productId !== productId);
}

export function lineTotal(line: CartLine): number {
  return lineTotalCents(line.quantity, line.unitPriceCents);
}

export function cartTotal(cart: ReadonlyArray<CartLine>): number {
  return cart.reduce((sum, line) => sum + lineTotal(line), 0);
}

export function itemCount(cart: ReadonlyArray<CartLine>): number {
  return cart.reduce((sum, line) => sum + (line.decimals ? 1 : Math.round(line.quantity / 1000)), 0);
}

/** Change to hand back ("vuelto"); null while the cash received does not cover the total. */
export function changeDue(totalCents: number, receivedCents: number | null): number | null {
  if (receivedCents === null || receivedCents < totalCents) return null;
  return receivedCents - totalCents;
}

/** Cash amounts a cashier taps instead of typing: the exact total, then the next common bills. */
export function quickCashOptions(totalCents: number): number[] {
  const bills = [100, 500, 1000, 2000, 5000, 10000];
  const options = new Set<number>([totalCents]);
  for (const bill of bills) {
    const rounded = Math.ceil(totalCents / bill) * bill;
    if (rounded > totalCents) options.add(rounded);
    if (options.size >= 4) break;
  }
  return [...options].filter((value) => value > 0).sort((a, b) => a - b);
}

/** After the catalog changes a price, the note shows the new one and names what changed. */
export function refreshPrices(cart: ReadonlyArray<CartLine>, prices: ReadonlyMap<string, number>): { cart: CartLine[]; changed: string[]; gone: string[] } {
  const changed: string[] = [];
  const gone: string[] = [];
  const next: CartLine[] = [];
  for (const line of cart) {
    const price = prices.get(line.productId);
    if (price === undefined) { gone.push(line.name); continue; }
    if (price !== line.unitPriceCents) changed.push(line.name);
    next.push({ ...line, unitPriceCents: price });
  }
  return { cart: next, changed, gone };
}

export function toSaleRequest(cart: ReadonlyArray<CartLine>, storeId: string | undefined, now = new Date()): RecordSale {
  return {
    ...(storeId ? { storeId } : {}),
    paymentMethod: 'CASH',
    clientOccurredAt: now.toISOString(),
    items: cart.map((line) => ({ productId: line.productId, quantity: toApiQuantity(line.quantity), clientUnitPriceCents: line.unitPriceCents })),
  };
}
