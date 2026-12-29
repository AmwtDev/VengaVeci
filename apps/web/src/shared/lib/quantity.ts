/**
 * Quantities travel as exact decimals with up to three places (thousandths).
 * Inside the client they are integers of thousandths, so sums and totals never
 * pick up binary rounding.
 */
export type Milli = number;

export function parseQuantity(text: string): Milli | null {
  const cleaned = text.trim().replace(',', '.');
  const match = /^(\d{1,7})(?:\.(\d{0,3}))?$/.exec(cleaned);
  if (!match) return null;
  const value = Number(match[1]) * 1000 + Number((match[2] ?? '').padEnd(3, '0'));
  return value > 0 ? value : null;
}

/** For JSON bodies: 1500 -> 1.5. The value has at most three decimals, so it is exact enough for the API. */
export function toApiQuantity(milli: Milli): number {
  return milli / 1000;
}

/** From API numbers or strings: 1.5 or "1.500" -> 1500. */
export function fromApiQuantity(value: number | string): Milli {
  const parsed = parseQuantity(String(value).replace(/^-/, ''));
  const magnitude = parsed ?? 0;
  return String(value).trim().startsWith('-') ? -magnitude : magnitude;
}

export function formatQuantity(milli: Milli): string {
  return new Intl.NumberFormat('es-EC', { maximumFractionDigits: 3 }).format(milli / 1000);
}

/** quantity x unit price, half up to the cent, like the POS Sales service. */
export function lineTotalCents(quantity: Milli, unitPriceCents: number): number {
  return Math.floor((quantity * unitPriceCents + 500) / 1000);
}
