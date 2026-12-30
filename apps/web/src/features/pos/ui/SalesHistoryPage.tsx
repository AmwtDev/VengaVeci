import { useState } from 'react';
import { formatCents } from '../../../shared/lib/money.ts';
import { formatDateTime, storeDay } from '../../../shared/lib/dates.ts';
import { formatQuantity, fromApiQuantity } from '../../../shared/lib/quantity.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { SkeletonRows } from '../../../shared/ui/Skeleton.tsx';
import { EmptyState, ErrorState, PageHeader } from '../../../shared/ui/States.tsx';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import type { Sale } from '../models/sales.ts';
import { salesRepository } from '../repository/salesRepository.ts';

export function SalesHistoryPage() {
  const [pages, setPages] = useState<Sale[][]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [moreError, setMoreError] = useState<Error | null>(null);
  const first = useAsync(async (signal) => {
    const page = await salesRepository.list(undefined, 20, signal);
    setPages([page.items]);
    setCursor(page.nextCursor);
    return page;
  }, []);
  const [open, setOpen] = useState<string | null>(null);
  const sales = pages.flat();
  const today = storeDay();
  const todayTotal = sales.filter((sale) => storeDay(sale.occurredAt) === today).reduce((sum, sale) => sum + sale.totalCents, 0);

  async function more() {
    if (!cursor) return;
    setLoadingMore(true); setMoreError(null);
    try {
      const page = await salesRepository.list(cursor);
      setPages((current) => [...current, page.items]);
      setCursor(page.nextCursor);
    } catch (error) { setMoreError(error as Error); } finally { setLoadingMore(false); }
  }

  return <>
    <PageHeader kicker="Cuadre de caja" title="Ventas" actions={<button className="button button-quiet" type="button" onClick={first.reload}><Icon name="refresh" size={16} />Actualizar</button>}>
      {first.data ? <>Hoy van <strong>{formatCents(todayTotal)}</strong> en las ventas que se ven abajo.</> : 'Lo que se ha cobrado en caja, de lo más reciente a lo más antiguo.'}
    </PageHeader>
    {first.error && <ErrorState error={first.error} onRetry={first.reload} />}
    <div className="card table-card">
      {first.firstLoad && <SkeletonRows rows={6} columns={4} />}
      {first.data && sales.length === 0 && <EmptyState icon="receipt" title="Todavía no hay ventas">Las ventas que cobres en caja aparecen aquí.</EmptyState>}
      {sales.length > 0 && <ul className="row-list">
        {sales.map((sale) => <li key={sale.saleId} className={open === sale.saleId ? 'is-open' : ''}>
          <button type="button" className="row" onClick={() => setOpen(open === sale.saleId ? null : sale.saleId)} aria-expanded={open === sale.saleId}>
            <span className="row-main"><strong>{formatDateTime(sale.occurredAt)}</strong><small>{sale.items.length} {sale.items.length === 1 ? 'producto' : 'productos'} · efectivo</small></span>
            <span className="row-amount">{formatCents(sale.totalCents)}</span>
            <Icon name="chevron" size={18} />
          </button>
          {open === sale.saleId && <table className="detail-table">
            <thead><tr><th scope="col">Producto</th><th scope="col" className="num">Cantidad</th><th scope="col" className="num">Precio</th><th scope="col" className="num">Total</th></tr></thead>
            <tbody>{sale.items.map((item, index) => <tr key={`${item.productId}-${index}`}>
              <td>{item.productName}</td>
              <td className="num">{formatQuantity(fromApiQuantity(item.quantity))}</td>
              <td className="num">{formatCents(item.unitPriceCents)}</td>
              <td className="num">{formatCents(item.lineTotalCents)}</td>
            </tr>)}</tbody>
          </table>}
        </li>)}
      </ul>}
      {moreError && <ErrorState error={moreError} onRetry={() => void more()} />}
      {cursor && <div className="list-foot"><button className="button button-quiet" type="button" onClick={() => void more()} disabled={loadingMore}>{loadingMore ? 'Cargando…' : 'Ver ventas anteriores'}</button></div>}
    </div>
  </>;
}
