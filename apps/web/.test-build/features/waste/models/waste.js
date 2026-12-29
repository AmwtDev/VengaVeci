export const expenseCategoryLabels = {
    RENT: 'Arriendo',
    UTILITIES: 'Luz, agua e internet',
    SUPPLIES: 'Insumos y fundas',
    TRANSPORT: 'Transporte y fletes',
    SALARIES: 'Sueldos',
    MAINTENANCE: 'Mantenimiento',
    TAXES: 'Impuestos y permisos',
    OTHER: 'Otro',
};
export const wasteReasonLabels = {
    EXPIRED: 'Caducado',
    DAMAGED: 'Dañado',
    SPOILED: 'Se echó a perder',
    OTHER: 'Otro motivo',
};
/** The photo rules of the Expenses and Waste service, checked before uploading. */
export const EVIDENCE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
export const EVIDENCE_MAX_BYTES = 10 * 1024 * 1024;
export const EVIDENCE_MAX_PER_RECORD = 5;
export function evidenceProblem(file, alreadyAttached) {
    if (alreadyAttached >= EVIDENCE_MAX_PER_RECORD)
        return 'Esta merma ya tiene 5 fotos.';
    if (!EVIDENCE_TYPES.includes(file.type))
        return 'Usa una foto JPG, PNG o WebP.';
    if (file.size <= 0)
        return 'El archivo está vacío.';
    if (file.size > EVIDENCE_MAX_BYTES)
        return 'La foto pesa más de 10 MB.';
    return null;
}
/** Totals per category, largest first, for the expenses summary. */
export function totalsByCategory(expenses) {
    const totals = new Map();
    for (const expense of expenses)
        totals.set(expense.category, (totals.get(expense.category) ?? 0) + expense.amountCents);
    return [...totals.entries()].map(([category, cents]) => ({ category, cents })).sort((a, b) => b.cents - a.cents);
}
