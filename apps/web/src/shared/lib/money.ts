/** Money is always integer cents (style guide: never float for money). Ecuador uses US dollars. */
const formatter = new Intl.NumberFormat('es-EC', { style: 'currency', currency: 'USD', minimumFractionDigits: 2 });

export function formatCents(cents: number): string {
  return formatter.format(cents / 100);
}

/**
 * Reads what a person types as a price ("1", "1.5", "1,50", "$ 2.25") into cents,
 * with string arithmetic so no binary rounding creeps in. Returns null when the
 * text is not a price with at most two decimals.
 */
export function parseCents(text: string): number | null {
  const cleaned = text.replace(/\$/g, '').replace(/\s/g, '').replace(',', '.');
  const match = /^(\d{1,9})(?:\.(\d{0,2}))?$/.exec(cleaned);
  if (!match) return null;
  const whole = Number(match[1]);
  const fraction = (match[2] ?? '').padEnd(2, '0');
  return whole * 100 + Number(fraction);
}

/** Cents back to the text a price input shows: 150 -> "1.50". */
export function centsToInput(cents: number): string {
  const whole = Math.trunc(cents / 100);
  return `${whole}.${String(cents % 100).padStart(2, '0')}`;
}
