import { useMemo, useState } from 'react';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { matchesSearch } from '../../catalog/models/catalog.ts';
import { catalogRepository } from '../../catalog/repository/catalogRepository.ts';
import { stockLevel, type StockLevel } from '../models/inventory.ts';
import { inventoryRepository } from '../repository/inventoryRepository.ts';

const levelOrder: Record<StockLevel, number> = { out: 0, low: 1, unknown: 2, ok: 3 };

/** Joins the catalog (names, units) with Inventory's balances, emptiest first. */
export function useStock() {
  const data = useAsync(async (signal) => {
    const [products, balances] = await Promise.all([catalogRepository.products({}, signal), inventoryRepository.balances(signal)]);
    return { products, balances };
  }, []);
  const [search, setSearch] = useState('');
  const [onlyLow, setOnlyLow] = useState(false);
  const rows = useMemo(() => (data.data?.products ?? [])
    .map((product) => {
      const onHand = data.data?.balances.get(product.productId);
      return { product, onHand, level: stockLevel(onHand) };
    })
    .filter((row) => matchesSearch(row.product, search))
    .filter((row) => !onlyLow || row.level === 'out' || row.level === 'low')
    .sort((a, b) => levelOrder[a.level] - levelOrder[b.level] || a.product.name.localeCompare(b.product.name, 'es')), [data.data, search, onlyLow]);
  const lowCount = (data.data?.products ?? []).filter((product) => {
    const level = stockLevel(data.data?.balances.get(product.productId));
    return level === 'out' || level === 'low';
  }).length;
  return { data, rows, search, setSearch, onlyLow, setOnlyLow, lowCount };
}
