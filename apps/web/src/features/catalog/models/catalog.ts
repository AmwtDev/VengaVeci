/** Visual Catalog contract types (contracts/openapi/visual-catalog.yaml). */
export type UnitOfMeasure = 'UNIT' | 'KILOGRAM' | 'GRAM' | 'LITER' | 'MILLILITER' | 'PACKAGE';
export type ProductStatus = 'DRAFT' | 'PUBLISHED';

export type Category = { code: string; name: string };

export type ProductTemplate = {
  templateId: string;
  categoryCode: string;
  code: string;
  name: string;
  description: string | null;
  unitOfMeasure: UnitOfMeasure;
};

export type Product = {
  productId: string;
  tenantId: string;
  templateId: string | null;
  categoryCode: string;
  name: string;
  description: string | null;
  unitOfMeasure: UnitOfMeasure;
  priceCents: number;
  status: ProductStatus;
  createdAt: string;
  updatedAt: string;
};

export type CreateProduct = {
  templateId?: string;
  categoryCode?: string;
  name?: string;
  description?: string;
  unitOfMeasure?: UnitOfMeasure;
  priceCents: number;
};

export type UpdateProduct = Partial<Pick<Product, 'name' | 'description' | 'categoryCode' | 'unitOfMeasure' | 'priceCents'>>;

export const unitLabels: Record<UnitOfMeasure, { long: string; short: string; decimals: boolean }> = {
  UNIT: { long: 'Unidad', short: 'u', decimals: false },
  PACKAGE: { long: 'Paquete', short: 'paq.', decimals: false },
  KILOGRAM: { long: 'Kilo', short: 'kg', decimals: true },
  GRAM: { long: 'Gramo', short: 'g', decimals: true },
  LITER: { long: 'Litro', short: 'L', decimals: true },
  MILLILITER: { long: 'Mililitro', short: 'ml', decimals: true },
};

export const statusLabels: Record<ProductStatus, string> = { DRAFT: 'Borrador', PUBLISHED: 'En venta' };

/** Short initials for a product tile when there is no photo: "Pan de yuca" -> "PY". */
export function initials(name: string): string {
  const words = name.split(/[\s-]+/).filter((word) => /^\p{L}/u.test(word));
  const meaningful = words.filter((word) => word.length > 2 || /^\p{Lu}/u.test(word));
  const chosen = meaningful.length ? meaningful : words;
  return chosen.slice(0, 2).map((word) => word[0]!.toUpperCase()).join('') || '·';
}

/** A stable warm colour for each category, chosen from the palette by the code. */
export function categoryHue(code: string): 'lime' | 'maize' | 'coral' | 'pacific' | 'brand' {
  const hues = ['lime', 'maize', 'coral', 'pacific', 'brand'] as const;
  let hash = 0;
  for (const char of code) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  return hues[hash % hues.length]!;
}

export function matchesSearch(product: Pick<Product, 'name' | 'description'>, search: string): boolean {
  const normalize = (text: string) => text.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase();
  const needle = normalize(search.trim());
  return !needle || normalize(`${product.name} ${product.description ?? ''}`).includes(needle);
}
