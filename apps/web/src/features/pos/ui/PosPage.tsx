import { useState } from 'react';
import { formatCents } from '../../../shared/lib/money.ts';
import { formatQuantity, parseQuantity } from '../../../shared/lib/quantity.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { Modal } from '../../../shared/ui/Modal.tsx';
import { Skeleton, SkeletonTiles } from '../../../shared/ui/Skeleton.tsx';
import { EmptyState, ErrorState, Notice } from '../../../shared/ui/States.tsx';
import { linkHandler } from '../../../app/router.ts';
import { unitLabels } from '../../catalog/models/catalog.ts';
import { CategoryChips } from '../../catalog/ui/CatalogPage.tsx';
import { PriceTag, ProductAvatar } from '../../catalog/ui/ProductAvatar.tsx';
import { stockLevel } from '../../inventory/models/inventory.ts';
import { itemCount, lineTotal, quickCashOptions, type CartLine } from '../use-cases/cart.ts';
import { usePos } from '../view-model/usePos.ts';

export function PosPage({ canManageCatalog }: { canManageCatalog: boolean }) {
  const vm = usePos();
  const busy = vm.step.kind === 'checking' || vm.step.kind === 'paying';
  return <div className="pos">
    <section className="pos-shelf" aria-label="Productos">
      <header className="pos-head">
        <div>
          <p className="kicker">Caja</p>
          <h1>¿Qué lleva, veci?</h1>
        </div>
        <label className="search-field">
          <Icon name="search" size={18} />
          <input type="search" placeholder="Buscar producto" value={vm.search} onChange={(event) => vm.setSearch(event.target.value)} aria-label="Buscar producto" />
        </label>
      </header>
      <CategoryChips categories={vm.categories.data ?? []} selected={vm.category} onSelect={vm.setCategory} />
      {vm.products.error && <ErrorState error={vm.products.error} onRetry={vm.products.reload} />}
      {vm.products.firstLoad && <SkeletonTiles count={12} />}
      {vm.products.data?.length === 0 && <EmptyState
        icon="tag"
        title="No hay productos a la venta"
        action={canManageCatalog ? <a className="button button-primary" href="/catalogo" onClick={linkHandler('/catalogo')}>Ir al catálogo</a> : undefined}
      >{canManageCatalog ? 'Pon productos a la venta desde el catálogo.' : 'Pídele al dueño que ponga productos a la venta.'}</EmptyState>}
      <div className="tile-grid tile-grid-pos">
        {vm.visible.map((product) => {
          const onHand = vm.stock.data?.get(product.productId);
          const level = stockLevel(onHand);
          const inCart = vm.cart.find((line) => line.productId === product.productId);
          return <button
            type="button"
            className={`tile pos-tile ${inCart ? 'is-in-cart' : ''}`}
            key={product.productId}
            onClick={() => vm.add(product)}
            disabled={busy}
            aria-label={`Agregar ${product.name}, ${formatCents(product.priceCents)}`}
          >
            {inCart && <span className="tile-count" aria-hidden="true">{formatQuantity(inCart.quantity)}</span>}
            <ProductAvatar name={product.name} categoryCode={product.categoryCode} />
            <strong>{product.name}</strong>
            <PriceTag cents={formatCents(product.priceCents)} unit={unitLabels[product.unitOfMeasure].short} />
            {vm.stock.firstLoad ? <Skeleton width="60%" height={12} /> : level !== 'unknown' &&
              <span className={`stock stock-${level}`}>{level === 'out' ? 'Sin stock' : `Quedan ${formatQuantity(onHand!)}`}</span>}
          </button>;
        })}
      </div>
    </section>

    {vm.cart.length > 0 && vm.step.kind !== 'done' && <a className="pos-summary" href="#nota" onClick={(event) => { event.preventDefault(); document.getElementById('nota')?.scrollIntoView({ behavior: 'smooth' }); }}>
      <span>{itemCount(vm.cart)} {itemCount(vm.cart) === 1 ? 'artículo' : 'artículos'} · Ver nota</span>
      <strong>{formatCents(vm.total)}</strong>
    </a>}

    <aside className="receipt" id="nota" aria-label="Nota de venta">
      <div className="receipt-paper">
        <header className="receipt-head">
          <h2>Nota de venta</h2>
          {vm.cart.length > 0 && <button className="link-button" type="button" onClick={vm.clear} disabled={busy}>Vaciar</button>}
        </header>
        {vm.step.kind === 'done' ? <SaleDone sale={vm.step.sale} changeCents={vm.step.changeCents} onNext={vm.newSale} /> : <>
          {vm.cart.length === 0 && <p className="receipt-empty">Toca un producto para agregarlo.</p>}
          <ul className="receipt-lines">
            {vm.cart.map((line) => <ReceiptLine key={line.productId} line={line} disabled={busy}
              onQuantity={(quantity) => vm.setLineQuantity(line.productId, quantity)}
              onRemove={() => vm.remove(line.productId)} />)}
          </ul>
          <div className="receipt-total">
            <span>Total{vm.cart.length > 0 && <small> · {itemCount(vm.cart)} {itemCount(vm.cart) === 1 ? 'artículo' : 'artículos'}</small>}</span>
            <strong>{formatCents(vm.total)}</strong>
          </div>
          {vm.cart.length > 0 && <div className="cash-box">
            <label className="field" htmlFor="received">Recibido en efectivo
              <div className="money-input">
                <span aria-hidden="true">$</span>
                <input id="received" inputMode="decimal" placeholder="0.00" value={vm.received} onChange={(event) => vm.setReceived(event.target.value)} aria-invalid={vm.received !== '' && vm.receivedCents === null} />
              </div>
            </label>
            <div className="chips" role="group" aria-label="Montos rápidos">
              {quickCashOptions(vm.total).map((cents) => <button key={cents} type="button" className="chip" onClick={() => vm.setReceived((cents / 100).toFixed(2))}>{formatCents(cents)}</button>)}
            </div>
            <p className="change" aria-live="polite">
              {vm.change !== null ? <>Vuelto <strong>{formatCents(vm.change)}</strong></>
                : vm.receivedCents !== null ? <span className="text-danger">Faltan {formatCents(vm.total - vm.receivedCents)}</span>
                  : <span className="text-muted">Escribe cuánto te dieron para calcular el vuelto.</span>}
            </p>
          </div>}
          {vm.error && <ErrorState error={vm.error} />}
          <button className="button button-primary button-block button-large" type="button" disabled={vm.cart.length === 0 || busy} onClick={() => void vm.checkout()}>
            {vm.step.kind === 'checking' ? 'Revisando la bodega…' : vm.step.kind === 'paying' ? 'Registrando…' : <>Cobrar {vm.cart.length > 0 && formatCents(vm.total)}</>}
          </button>
          <p className="receipt-note">Pago en efectivo. La venta se registra con el precio del catálogo.</p>
        </>}
      </div>
    </aside>

    <Modal title="Falta en la bodega" open={vm.step.kind === 'short'} onClose={vm.cancelCheckout} footer={<>
      <button className="button button-quiet" type="button" onClick={vm.cancelCheckout}>Revisar la nota</button>
      <button className="button button-primary" type="button" onClick={() => void vm.payAnyway()}>Cobrar igual</button>
    </>}>
      <p>Según el inventario no alcanza para:</p>
      <ul className="plain-list">
        {vm.step.kind === 'short' && vm.step.items.map((item) => <li key={item.name}><strong>{item.name}</strong> · {item.onHand === null ? 'sin dato' : `hay ${formatQuantity(Math.round(item.onHand * 1000))}`}</li>)}
      </ul>
      <Notice tone="info">Si el producto está en la percha, puedes cobrar igual; luego registra el ingreso en Bodega.</Notice>
    </Modal>
  </div>;
}

function ReceiptLine({ line, disabled, onQuantity, onRemove }: {
  line: CartLine; disabled: boolean; onQuantity: (quantity: number) => void; onRemove: () => void;
}) {
  const [draft, setDraft] = useState<string | null>(null);
  const step = 1000;
  return <li className="receipt-line">
    <div className="receipt-line-name">
      <strong>{line.name}</strong>
      <small>{formatCents(line.unitPriceCents)} / {line.unitShort}</small>
    </div>
    <div className="stepper">
      {!line.decimals && <button type="button" className="icon-button" onClick={() => onQuantity(line.quantity - step)} disabled={disabled} aria-label={`Quitar uno de ${line.name}`}><Icon name="minus" size={16} /></button>}
      <input
        aria-label={`Cantidad de ${line.name}`}
        inputMode="decimal"
        value={draft ?? formatQuantity(line.quantity)}
        disabled={disabled}
        onFocus={(event) => { setDraft(formatQuantity(line.quantity)); event.target.select(); }}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={() => { const parsed = draft === null ? null : parseQuantity(draft); if (parsed !== null) onQuantity(line.decimals ? parsed : Math.max(1000, Math.round(parsed / 1000) * 1000)); setDraft(null); }}
      />
      {!line.decimals && <button type="button" className="icon-button" onClick={() => onQuantity(line.quantity + step)} disabled={disabled} aria-label={`Agregar uno de ${line.name}`}><Icon name="plus" size={16} /></button>}
    </div>
    <span className="receipt-line-total">{formatCents(lineTotal(line))}</span>
    <button type="button" className="icon-button icon-button-danger" onClick={onRemove} disabled={disabled} aria-label={`Quitar ${line.name}`}><Icon name="trash" size={16} /></button>
  </li>;
}

function SaleDone({ sale, changeCents, onNext }: { sale: { saleId: string; totalCents: number }; changeCents: number | null; onNext: () => void }) {
  return <div className="sale-done" role="status">
    <span className="sale-done-icon"><Icon name="check" size={28} /></span>
    <h3>¡Venta registrada!</h3>
    <p>Total {formatCents(sale.totalCents)}{changeCents !== null && <> · vuelto <strong>{formatCents(changeCents)}</strong></>}</p>
    <small>Venta {sale.saleId.slice(0, 8)}</small>
    <button className="button button-primary button-block" type="button" onClick={onNext} autoFocus>Siguiente cliente</button>
  </div>;
}
