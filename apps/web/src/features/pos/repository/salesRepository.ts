import { query, requestJson } from '../../../shared/api/client.ts';
import type { Availability, RecordSale, Sale, SalePage } from '../models/sales.ts';

const base = '/api/sales/api/v1/sales';

export const salesRepository = {
  list: (cursor?: string, limit = 20, signal?: AbortSignal) => requestJson<SalePage>(`${base}${query({ limit, cursor })}`, { signal }),
  record: (body: RecordSale, idempotencyKey: string) => requestJson<Sale>(base, { method: 'POST', body, idempotencyKey }),
  availability: (items: Array<{ productId: string; quantity: number }>) =>
    requestJson<Availability>(`${base}/availability`, { method: 'POST', body: { items } }),
};
