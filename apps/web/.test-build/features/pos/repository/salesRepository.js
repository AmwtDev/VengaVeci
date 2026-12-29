import { query, requestJson } from "../../../shared/api/client.js";
const base = '/api/sales/api/v1/sales';
export const salesRepository = {
    list: (cursor, limit = 20, signal) => requestJson(`${base}${query({ limit, cursor })}`, { signal }),
    record: (body, idempotencyKey) => requestJson(base, { method: 'POST', body, idempotencyKey }),
    availability: (items) => requestJson(`${base}/availability`, { method: 'POST', body: { items } }),
};
