import { linkHandler } from '../../../app/router.ts';
import { formatDateTime, formatTime, monthStart, storeDay } from '../../../shared/lib/dates.ts';
import { formatCents } from '../../../shared/lib/money.ts';
import { formatQuantity } from '../../../shared/lib/quantity.ts';
import { Icon, type IconName } from '../../../shared/ui/Icon.tsx';
import { Skeleton, SkeletonRows } from '../../../shared/ui/Skeleton.tsx';
import { Badge, EmptyState, ErrorState } from '../../../shared/ui/States.tsx';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { unitLabels } from '../../catalog/models/catalog.ts';
import { ProductAvatar } from '../../catalog/ui/ProductAvatar.tsx';
import { useStock } from '../../inventory/view-model/useStock.ts';
import { salesRepository } from '../../pos/repository/salesRepository.ts';
import { wasteRepository } from '../../waste/repository/wasteRepository.ts';

function greeting(): string {
  const hour = Number(new Intl.DateTimeFormat('es-EC', { timeZone: 'America/Guayaquil', hour: 'numeric', hour12: false }).format(new Date()));
  if (hour < 12) return 'Buenos días';
  if (hour < 19) return 'Buenas tardes';
  return 'Buenas noches';
}

/** Each block loads on its own, so one slow service never blanks the whole page. */
export function DashboardPage({ name }: { name: string }) {
  const today = storeDay();
  const sales = useAsync((signal) => salesRepository.list(undefined, 50, signal), []);
  const expenses = useAsync((signal) => wasteRepository.expenses({ from: monthStart(today), to: today, limit: 1 }, signal), [today]);
  const stock = useStock();
  const todaySales = (sales.data?.items ?? []).filter((sale) => storeDay(sale.occurredAt) === today);
  const todayTotal = todaySales.reduce((sum, sale) => sum + sale.totalCents, 0);
  const lowRows = stock.rows.filter((row) => row.level === 'out' || row.level === 'low').slice(0, 5);

  return <>
    <section className="welcome">
      <div>
        <p className="kicker">{new Intl.DateTimeFormat('es-EC', { timeZone: 'America/Guayaquil', weekday: 'long', day: 'numeric', month: 'long' }).format(new Date())}</p>
        <h1>{greeting()}, {name}</h1>
        <p className="page-lead">Así va la tienda hoy.</p>
      </div>
      <a className="button button-accent button-large" href="/caja" onClick={linkHandler('/caja')}><Icon name="register" />Abrir caja</a>
    </section>

    <div className="metric-grid">
      <Metric icon="register" label="Vendido hoy" loading={sales.firstLoad} error={sales.error}
        value={formatCents(todayTotal)} detail={`${todaySales.length} ${todaySales.length === 1 ? 'venta' : 'ventas'}`} feature />
      <Metric icon="wallet" label="Gastos del mes" loading={expenses.firstLoad} error={expenses.error}
        value={expenses.data ? formatCents(expenses.data.totalCents) : ''} detail="Desde el día 1" />
      <Metric icon="box" label="Por reponer" loading={stock.data.firstLoad} error={stock.data.error}
        value={String(stock.lowCount)} detail={stock.lowCount === 1 ? 'producto agotado o con poco' : 'productos agotados o con poco'} />
    </div>

    <div className="split">
      <section className="card">
        <header className="card-head"><h2>Por reponer</h2><a className="link" href="/bodega" onClick={linkHandler('/bodega')}>Ver bodega</a></header>
        {stock.data.error && <ErrorState error={stock.data.error} onRetry={stock.data.reload} />}
        {stock.data.firstLoad && <SkeletonRows rows={4} columns={2} />}
        {stock.data.data && lowRows.length === 0 && <EmptyState icon="check" title="La percha está completa">Ningún producto está por acabarse.</EmptyState>}
        <ul className="mini-list">
          {lowRows.map(({ product, onHand, level }) => <li key={product.productId}>
            <ProductAvatar name={product.name} categoryCode={product.categoryCode} size="sm" />
            <span><strong>{product.name}</strong><small>{onHand === undefined ? 'Sin ingresos' : `${formatQuantity(onHand)} ${unitLabels[product.unitOfMeasure].short}`}</small></span>
            <Badge tone={level === 'out' ? 'danger' : 'warning'}>{level === 'out' ? 'Agotado' : 'Poco'}</Badge>
          </li>)}
        </ul>
      </section>
      <section className="card">
        <header className="card-head"><h2>Últimas ventas</h2><a className="link" href="/ventas" onClick={linkHandler('/ventas')}>Ver todas</a></header>
        {sales.error && <ErrorState error={sales.error} onRetry={sales.reload} />}
        {sales.firstLoad && <SkeletonRows rows={4} columns={2} />}
        {sales.data && sales.data.items.length === 0 && <EmptyState icon="receipt" title="Todavía no hay ventas">La primera venta del día aparece aquí.</EmptyState>}
        <ul className="mini-list">
          {(sales.data?.items ?? []).slice(0, 5).map((sale) => <li key={sale.saleId}>
            <span className="mini-icon"><Icon name="receipt" size={18} /></span>
            <span><strong>{sale.items.map((item) => item.productName).slice(0, 2).join(', ')}{sale.items.length > 2 ? ` y ${sale.items.length - 2} más` : ''}</strong><small>{storeDay(sale.occurredAt) === today ? `Hoy, ${formatTime(sale.occurredAt)}` : formatDateTime(sale.occurredAt)}</small></span>
            <strong className="mini-amount">{formatCents(sale.totalCents)}</strong>
          </li>)}
        </ul>
      </section>
    </div>
  </>;
}

function Metric({ icon, label, value, detail, loading, error, feature = false }: {
  icon: IconName; label: string; value: string; detail: string; loading: boolean; error?: Error; feature?: boolean;
}) {
  return <div className={`card metric ${feature ? 'metric-feature' : ''}`}>
    <span className="metric-label"><Icon name={icon} size={18} />{label}</span>
    {loading ? <><Skeleton width="65%" height={34} /><Skeleton width="45%" height={12} /></>
      : error ? <span className="metric-detail text-danger">No se pudo cargar</span>
        : <><strong className="metric-value">{value}</strong><span className="metric-detail">{detail}</span></>}
  </div>;
}
