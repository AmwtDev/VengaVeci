/** POS Sales contract types (contracts/openapi/pos-sales.yaml). Quantities arrive as JSON numbers. */
export type SaleLine = { productId: string; productName: string; quantity: number; unitPriceCents: number; lineTotalCents: number };

export type Sale = {
  saleId: string;
  tenantId: string;
  storeId: string | null;
  status: string;
  paymentMethod: 'CASH';
  totalCents: number;
  items: SaleLine[];
  correlationId: string;
  clientOccurredAt: string | null;
  occurredAt: string;
};

export type SalePage = { items: Sale[]; nextCursor: string | null };

export type RecordSale = {
  storeId?: string;
  paymentMethod: 'CASH';
  clientOccurredAt?: string;
  items: Array<{ productId: string; quantity: number; clientUnitPriceCents: number }>;
};

export type Availability = {
  source: 'INVENTORY' | 'FALLBACK';
  items: Array<{ productId: string; onHand: number | null; status: 'AVAILABLE' | 'INSUFFICIENT' | 'UNKNOWN' }>;
};
