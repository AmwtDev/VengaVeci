import { useCallback, useMemo, useState } from 'react';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { matchesSearch, type CreateProduct, type Product, type UpdateProduct } from '../models/catalog.ts';
import { catalogRepository } from '../repository/catalogRepository.ts';

export function useCatalog() {
  const products = useAsync((signal) => catalogRepository.products({}, signal), []);
  const categories = useAsync((signal) => catalogRepository.categories(signal), []);
  const [search, setSearch] = useState('');
  const [category, setCategory] = useState<string | null>(null);
  const [pending, setPending] = useState<string | null>(null);

  const visible = useMemo(() => (products.data ?? [])
    .filter((product) => !category || product.categoryCode === category)
    .filter((product) => matchesSearch(product, search))
    .sort((a, b) => a.name.localeCompare(b.name, 'es')), [products.data, category, search]);

  const categoryName = useCallback((code: string) =>
    categories.data?.find((item) => item.code === code)?.name ?? code, [categories.data]);

  const run = useCallback(async <T,>(key: string, action: () => Promise<T>) => {
    setPending(key);
    try { return await action(); } finally { setPending(null); products.reload(); }
  }, [products]);

  return {
    products, categories, visible, search, setSearch, category, setCategory, categoryName, pending,
    create: (body: CreateProduct) => run('create', () => catalogRepository.create(body)),
    update: (product: Product, body: UpdateProduct) => run(product.productId, () => catalogRepository.update(product.productId, body)),
    togglePublication: (product: Product) => run(product.productId, () => product.status === 'PUBLISHED'
      ? catalogRepository.withdraw(product.productId)
      : catalogRepository.publish(product.productId)),
  };
}
