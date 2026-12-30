/** Inventory and Stock Ledger contract types (contracts/openapi/inventory-kardex.yaml). */
export type MovementType = 'RECEIPT' | 'SALE' | 'WASTE' | 'ADJUSTMENT';

export type Balance = { productId: string; onHand: number; updatedAt: string };

export type Movement = {
  movementId: string;
  type: MovementType;
  quantityDelta: number;
  balanceAfter: number;
  unitCostCents: number | null;
  lotId: string | null;
  referenceType: string;
  referenceId: string;
  occurredAt: string;
};

export type Kardex = { productId: string; onHand: number; items: Movement[]; nextCursor: string | null };

export type ReceiptLine = { productId: string; quantity: number; unitCostCents: number; expiresOn?: string };
export type CreateReceipt = { supplierReference?: string; receivedAt?: string; items: ReceiptLine[] };
export type StockReceipt = { receiptId: string; supplierReference: string | null; receivedAt: string; createdAt: string };

export const movementLabels: Record<MovementType, string> = {
  RECEIPT: 'Ingreso',
  SALE: 'Venta',
  WASTE: 'Merma',
  ADJUSTMENT: 'Ajuste',
};

/** At or below this many units a product shows as running low. */
export const LOW_STOCK_MILLI = 5000;

export type StockLevel = 'out' | 'low' | 'ok' | 'unknown';

export function stockLevel(onHandMilli: number | undefined): StockLevel {
  if (onHandMilli === undefined) return 'unknown';
  if (onHandMilli <= 0) return 'out';
  if (onHandMilli <= LOW_STOCK_MILLI) return 'low';
  return 'ok';
}
