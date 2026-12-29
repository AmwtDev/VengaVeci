/** The shops are in Ecuador, so days and times are shown in America/Guayaquil. */
export const STORE_ZONE = 'America/Guayaquil';

const dayFormat = new Intl.DateTimeFormat('es-EC', { timeZone: STORE_ZONE, year: 'numeric', month: '2-digit', day: '2-digit' });
const shortDate = new Intl.DateTimeFormat('es-EC', { timeZone: STORE_ZONE, day: 'numeric', month: 'short' });
const time = new Intl.DateTimeFormat('es-EC', { timeZone: STORE_ZONE, hour: '2-digit', minute: '2-digit' });

/** YYYY-MM-DD of an instant in the store's zone. */
export function storeDay(instant: Date | string = new Date()): string {
  const parts = dayFormat.formatToParts(typeof instant === 'string' ? new Date(instant) : instant);
  const part = (type: string) => parts.find((item) => item.type === type)?.value ?? '';
  return `${part('year')}-${part('month')}-${part('day')}`;
}

/** First day of the month of a YYYY-MM-DD day. */
export function monthStart(day: string): string {
  return `${day.slice(0, 8)}01`;
}

export function formatShortDate(value: string): string {
  // A bare date (YYYY-MM-DD) is a calendar day, not an instant: read it at noon in the zone.
  const date = /^\d{4}-\d{2}-\d{2}$/.test(value) ? new Date(`${value}T12:00:00-05:00`) : new Date(value);
  return shortDate.format(date);
}

export function formatTime(instant: string): string {
  return time.format(new Date(instant));
}

export function formatDateTime(instant: string): string {
  return `${formatShortDate(instant)} · ${formatTime(instant)}`;
}
