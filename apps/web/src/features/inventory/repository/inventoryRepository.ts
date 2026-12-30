import { query, requestJson } from '../../../shared/api/client.ts';
import { fromApiQuantity } from '../../../shared/lib/quantity.ts';
import type { Balance, CreateReceipt, Kardex, StockReceipt } from '../models/inventory.ts';

const base = '/api/inventory/api/v1/inventory';

export const inventoryRepository = {
  /** On-hand quantities by product, in thousandths. */
  balances: async (signal?: AbortSignal): Promise<Map<string, number>> => {
    const result = await requestJson<{ items: Balance[] }>(`${base}/balances`, { signal });
    return new Map(result.items.map((item) => [item.productId, fromApiQuantity(item.onHand)]));
  },
  kardex: (productId: string, cursor?: string, signal?: AbortSignal) =>
    requestJson<Kardex>(`${base}/kardex${query({ productId, cursor, limit: 20 })}`, { signal }),
  receive: (body: CreateReceipt, idempotencyKey: string) =>
    requestJson<StockReceipt>(`${base}/receipts`, { method: 'POST', body, idempotencyKey }),
};
