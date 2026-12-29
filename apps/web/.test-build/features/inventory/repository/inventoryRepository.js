import { query, requestJson } from "../../../shared/api/client.js";
import { fromApiQuantity } from "../../../shared/lib/quantity.js";
const base = '/api/inventory/api/v1/inventory';
export const inventoryRepository = {
    /** On-hand quantities by product, in thousandths. */
    balances: async (signal) => {
        const result = await requestJson(`${base}/balances`, { signal });
        return new Map(result.items.map((item) => [item.productId, fromApiQuantity(item.onHand)]));
    },
    kardex: (productId, cursor, signal) => requestJson(`${base}/kardex${query({ productId, cursor, limit: 20 })}`, { signal }),
    receive: (body, idempotencyKey) => requestJson(`${base}/receipts`, { method: 'POST', body, idempotencyKey }),
};
