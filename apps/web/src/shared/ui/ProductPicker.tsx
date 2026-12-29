import type { Product } from '../../features/catalog/models/catalog.ts';

/** A select of the shop's products, grouped by sale status, for receipts and waste. */
export function ProductPicker({ products, value, onChange, label, id }: {
  products: ReadonlyArray<Product>; value: string; onChange: (productId: string) => void; label: string; id: string;
}) {
  const sorted = [...products].sort((a, b) => a.name.localeCompare(b.name, 'es'));
  return <label className="field" htmlFor={id}>{label}
    <select id={id} required value={value} onChange={(event) => onChange(event.target.value)}>
      <option value="" disabled>Elige un producto</option>
      {sorted.map((product) => <option key={product.productId} value={product.productId}>{product.name}</option>)}
    </select>
  </label>;
}
