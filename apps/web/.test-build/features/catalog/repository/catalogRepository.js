import { query, requestJson } from "../../../shared/api/client.js";
const base = '/api/catalog/api/v1/catalog';
export const catalogRepository = {
    categories: (signal) => requestJson(`${base}/categories`, { signal }).then((result) => result.items),
    templates: (categoryCode, signal) => requestJson(`${base}/templates${query({ categoryCode })}`, { signal }).then((result) => result.items),
    products: (filter = {}, signal) => requestJson(`${base}/products${query(filter)}`, { signal }).then((result) => result.items),
    create: (body) => requestJson(`${base}/products`, { method: 'POST', body }),
    update: (productId, body) => requestJson(`${base}/products/${encodeURIComponent(productId)}`, { method: 'PATCH', body }),
    publish: (productId) => requestJson(`${base}/products/${encodeURIComponent(productId)}/publication`, { method: 'POST' }),
    withdraw: (productId) => requestJson(`${base}/products/${encodeURIComponent(productId)}/withdrawal`, { method: 'POST' }),
};
