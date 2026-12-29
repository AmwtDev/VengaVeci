import { useState, type FormEvent } from 'react';
import { newId } from '../../../shared/api/client.ts';
import { formatShortDate, monthStart, storeDay } from '../../../shared/lib/dates.ts';
import { formatCents, parseCents } from '../../../shared/lib/money.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { Modal } from '../../../shared/ui/Modal.tsx';
import { SkeletonMetrics, SkeletonRows } from '../../../shared/ui/Skeleton.tsx';
import { EmptyState, ErrorState, Notice, PageHeader } from '../../../shared/ui/States.tsx';
import { useToast } from '../../../shared/ui/Toast.tsx';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { readStoreId } from '../../../shared/view-model/useStoreId.ts';
import { expenseCategoryLabels, totalsByCategory, type ExpenseCategory } from '../models/waste.ts';
import { wasteRepository } from '../repository/wasteRepository.ts';

export function ExpensesPage() {
  const today = storeDay();
  const [range, setRange] = useState({ from: monthStart(today), to: today });
  const expenses = useAsync((signal) => wasteRepository.expenses({ from: range.from, to: range.to, limit: 100 }, signal), [range.from, range.to]);
  const [adding, setAdding] = useState(false);
  const toast = useToast();
  const totals = totalsByCategory(expenses.data?.items ?? []);
  const largest = totals[0]?.cents ?? 0;

  return <>
    <PageHeader kicker="Gastos del local" title="Gastos" actions={<button className="button button-primary" type="button" onClick={() => setAdding(true)}><Icon name="plus" size={18} />Anotar gasto</button>}>
      Solo tú ves esta sección. Sirve para saber cuánto deja de verdad la tienda.
    </PageHeader>
    <div className="toolbar">
      <label className="field field-inline">Desde<input type="date" value={range.from} max={range.to} onChange={(event) => setRange({ ...range, from: event.target.value })} /></label>
      <label className="field field-inline">Hasta<input type="date" value={range.to} min={range.from} max={today} onChange={(event) => setRange({ ...range, to: event.target.value })} /></label>
    </div>
    {expenses.error && <ErrorState error={expenses.error} onRetry={expenses.reload} />}
    {expenses.firstLoad ? <SkeletonMetrics count={2} /> : expenses.data && <div className="metric-grid metric-grid-2">
      <div className="card metric metric-feature">
        <span className="metric-label">Total del período</span>
        <strong className="metric-value">{formatCents(expenses.data.totalCents)}</strong>
        <span className="metric-detail">{formatShortDate(range.from)} al {formatShortDate(range.to)}</span>
      </div>
      <div className="card metric">
        <span className="metric-label">En qué se fue</span>
        {totals.length === 0 ? <span className="metric-detail">Sin gastos en estas fechas.</span> : <ul className="bar-list">
          {totals.slice(0, 4).map((total) => <li key={total.category}>
            <span>{expenseCategoryLabels[total.category]}</span>
            <span className="bar" aria-hidden="true"><span style={{ width: `${Math.max(4, Math.round((total.cents / largest) * 100))}%` }} /></span>
            <strong>{formatCents(total.cents)}</strong>
          </li>)}
        </ul>}
      </div>
    </div>}
    <div className="card table-card">
      {expenses.firstLoad && <SkeletonRows rows={5} columns={3} />}
      {expenses.data && expenses.data.items.length === 0 && <EmptyState icon="wallet" title="Sin gastos en estas fechas">Anota el arriendo, la luz o las fundas para ver cuánto gastas al mes.</EmptyState>}
      {expenses.data && expenses.data.items.length > 0 && <table className="data-table">
        <thead><tr><th scope="col">Fecha</th><th scope="col">Concepto</th><th scope="col" className="num">Monto</th></tr></thead>
        <tbody>{expenses.data.items.map((expense) => <tr key={expense.expenseId}>
          <td>{formatShortDate(expense.expenseDate)}</td>
          <td><strong>{expenseCategoryLabels[expense.category]}</strong>{(expense.description || expense.supplierReference) && <small className="cell-sub">{[expense.description, expense.supplierReference].filter(Boolean).join(' · ')}</small>}</td>
          <td className="num">{formatCents(expense.amountCents)}</td>
        </tr>)}</tbody>
      </table>}
      {expenses.data?.nextCursor && <p className="list-foot text-muted">Se muestran los 100 más recientes; acorta las fechas para ver el resto.</p>}
    </div>
    {adding && <AddExpenseModal onClose={() => setAdding(false)} onDone={() => { setAdding(false); expenses.reload(); toast('success', 'Gasto anotado.'); }} />}
  </>;
}

function AddExpenseModal({ onClose, onDone }: { onClose: () => void; onDone: () => void }) {
  const today = storeDay();
  const [form, setForm] = useState({ category: 'SUPPLIES' as ExpenseCategory, amount: '', expenseDate: today, description: '', supplierReference: '' });
  const [error, setError] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const [attempt] = useState(newId);
  async function submit(event: FormEvent) {
    event.preventDefault();
    const amountCents = parseCents(form.amount);
    if (amountCents === null || amountCents <= 0) { setError(new Error('Escribe el monto con hasta dos decimales, por ejemplo 25.50.')); return; }
    if (form.category === 'OTHER' && !form.description.trim()) { setError(new Error('Para "Otro" cuenta en qué fue el gasto.')); return; }
    setBusy(true); setError(null);
    try {
      const storeId = readStoreId();
      await wasteRepository.createExpense({
        ...(storeId ? { storeId } : {}),
        category: form.category, amountCents, expenseDate: form.expenseDate,
        description: form.description.trim() || undefined, supplierReference: form.supplierReference.trim() || undefined,
      }, attempt);
      onDone();
    } catch (cause) { setError(cause as Error); } finally { setBusy(false); }
  }
  return <Modal title="Anotar gasto" open onClose={onClose} footer={<>
    <button className="button button-quiet" type="button" onClick={onClose}>Cancelar</button>
    <button className="button button-primary" type="submit" form="expense" disabled={busy}>{busy ? 'Guardando…' : 'Guardar'}</button>
  </>}>
    <form id="expense" className="form" onSubmit={submit}>
      <label className="field">Tipo de gasto<select value={form.category} onChange={(event) => setForm({ ...form, category: event.target.value as ExpenseCategory })}>
        {Object.entries(expenseCategoryLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></label>
      <div className="field-row">
        <label className="field">Monto<div className="money-input"><span aria-hidden="true">$</span><input inputMode="decimal" required value={form.amount} onChange={(event) => setForm({ ...form, amount: event.target.value })} placeholder="0.00" /></div></label>
        <label className="field">Fecha<input type="date" required max={today} value={form.expenseDate} onChange={(event) => setForm({ ...form, expenseDate: event.target.value })} /></label>
      </div>
      <label className="field">Detalle{form.category === 'OTHER' ? '' : ' (opcional)'}<input maxLength={200} required={form.category === 'OTHER'} value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} placeholder="Ej. Fundas de despacho" /></label>
      <label className="field">Proveedor o factura (opcional)<input maxLength={120} value={form.supplierReference} onChange={(event) => setForm({ ...form, supplierReference: event.target.value })} /></label>
      {error && <Notice tone="danger">{error.message}</Notice>}
    </form>
  </Modal>;
}
