import { categoryHue, initials } from '../models/catalog.ts';

/** Initials on a category colour, like the hand-painted labels on a shop shelf. */
export function ProductAvatar({ name, categoryCode, size = 'md' }: { name: string; categoryCode: string; size?: 'sm' | 'md' }) {
  return <span className={`product-avatar hue-${categoryHue(categoryCode)} avatar-${size}`} aria-hidden="true">{initials(name)}</span>;
}

export function PriceTag({ cents, unit }: { cents: string; unit?: string }) {
  return <span className="price-tag">{cents}{unit && <small>/{unit}</small>}</span>;
}
