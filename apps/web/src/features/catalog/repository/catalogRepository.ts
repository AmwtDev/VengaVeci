import { query, requestJson } from '../../../shared/api/client.ts';
import type { Category, CreateProduct, Product, ProductStatus, ProductTemplate, UpdateProduct } from '../models/catalog.ts';

const base = '/api/catalog/api/v1/catalog';

export const catalogRepository = {
  categories: (signal?: AbortSignal) =>
    requestJson<{ items: Category[] }>(`${base}/categories`, { signal }).then((result) => result.items),
  templates: (categoryCode?: string, signal?: AbortSignal) =>
    requestJson<{ items: ProductTemplate[] }>(`${base}/templates${query({ categoryCode })}`, { signal }).then((result) => result.items),
  products: (filter: { status?: ProductStatus; categoryCode?: string } = {}, signal?: AbortSignal) =>
    requestJson<{ items: Product[] }>(`${base}/products${query(filter)}`, { signal }).then((result) => result.items),
  create: (body: CreateProduct) => requestJson<Product>(`${base}/products`, { method: 'POST', body }),
  update: (productId: string, body: UpdateProduct) =>
    requestJson<Product>(`${base}/products/${encodeURIComponent(productId)}`, { method: 'PATCH', body }),
  publish: (productId: string) =>
    requestJson<{ productId: string; status: ProductStatus }>(`${base}/products/${encodeURIComponent(productId)}/publication`, { method: 'POST' }),
  withdraw: (productId: string) =>
    requestJson<{ productId: string; status: ProductStatus }>(`${base}/products/${encodeURIComponent(productId)}/withdrawal`, { method: 'POST' }),
};
