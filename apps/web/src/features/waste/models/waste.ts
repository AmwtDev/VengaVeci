/** Expenses and Waste contract types (contracts/openapi/expenses-waste.yaml). */
export type ExpenseCategory = 'RENT' | 'UTILITIES' | 'SUPPLIES' | 'TRANSPORT' | 'SALARIES' | 'MAINTENANCE' | 'TAXES' | 'OTHER';
export type WasteReason = 'EXPIRED' | 'DAMAGED' | 'SPOILED' | 'OTHER';

export type Expense = {
  expenseId: string;
  storeId: string | null;
  category: ExpenseCategory;
  amountCents: number;
  expenseDate: string;
  description: string | null;
  supplierReference: string | null;
  createdAt: string;
};
export type ExpensePage = { items: Expense[]; totalCents: number; nextCursor: string | null };
export type CreateExpense = {
  storeId?: string; category: ExpenseCategory; amountCents: number; expenseDate: string; description?: string; supplierReference?: string;
};

export type WasteItem = { lineNumber: number; productId: string; quantity: number | string; reason: WasteReason };
export type WasteRecord = { wasteId: string; storeId: string | null; occurredAt: string; note: string | null; createdAt: string; items: WasteItem[] };
export type WastePage = { items: WasteRecord[]; nextCursor: string | null };
export type CreateWaste = {
  storeId?: string; occurredAt?: string; note?: string; items: Array<{ productId: string; quantity: number; reason: WasteReason }>;
};

export type EvidenceStatus = 'PENDING_UPLOAD' | 'UPLOADED';
export type EvidenceUpload = {
  evidenceId: string; status: EvidenceStatus; uploadUrl: string; uploadMethod: 'PUT'; uploadHeaders: Record<string, string>; expiresAt: string;
};
export type Evidence = {
  evidenceId: string; contentType: string; status: EvidenceStatus; sizeBytes: number | null; createdAt: string;
  uploadedAt: string | null; downloadUrl: string | null; downloadExpiresAt: string | null;
};

export const expenseCategoryLabels: Record<ExpenseCategory, string> = {
  RENT: 'Arriendo',
  UTILITIES: 'Luz, agua e internet',
  SUPPLIES: 'Insumos y fundas',
  TRANSPORT: 'Transporte y fletes',
  SALARIES: 'Sueldos',
  MAINTENANCE: 'Mantenimiento',
  TAXES: 'Impuestos y permisos',
  OTHER: 'Otro',
};

export const wasteReasonLabels: Record<WasteReason, string> = {
  EXPIRED: 'Caducado',
  DAMAGED: 'Dañado',
  SPOILED: 'Se echó a perder',
  OTHER: 'Otro motivo',
};

/** The photo rules of the Expenses and Waste service, checked before uploading. */
export const EVIDENCE_TYPES = ['image/jpeg', 'image/png', 'image/webp'] as const;
export const EVIDENCE_MAX_BYTES = 10 * 1024 * 1024;
export const EVIDENCE_MAX_PER_RECORD = 5;

export function evidenceProblem(file: { type: string; size: number }, alreadyAttached: number): string | null {
  if (alreadyAttached >= EVIDENCE_MAX_PER_RECORD) return 'Esta merma ya tiene 5 fotos.';
  if (!(EVIDENCE_TYPES as ReadonlyArray<string>).includes(file.type)) return 'Usa una foto JPG, PNG o WebP.';
  if (file.size <= 0) return 'El archivo está vacío.';
  if (file.size > EVIDENCE_MAX_BYTES) return 'La foto pesa más de 10 MB.';
  return null;
}

/** Totals per category, largest first, for the expenses summary. */
export function totalsByCategory(expenses: ReadonlyArray<Expense>): Array<{ category: ExpenseCategory; cents: number }> {
  const totals = new Map<ExpenseCategory, number>();
  for (const expense of expenses) totals.set(expense.category, (totals.get(expense.category) ?? 0) + expense.amountCents);
  return [...totals.entries()].map(([category, cents]) => ({ category, cents })).sort((a, b) => b.cents - a.cents);
}
