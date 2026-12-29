import { useState, type FormEvent } from 'react';
import { newId } from '../../../shared/api/client.ts';
import { formatShortDate, formatDateTime, storeDay } from '../../../shared/lib/dates.ts';
import { formatCents, parseCents } from '../../../shared/lib/money.ts';
import { formatQuantity, fromApiQuantity, parseQuantity, toApiQuantity } from '../../../shared/lib/quantity.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { Modal } from '../../../shared/ui/Modal.tsx';
import { ProductPicker } from '../../../shared/ui/ProductPicker.tsx';
import { SkeletonRows } from '../../../shared/ui/Skeleton.tsx';
import { Badge, EmptyState, ErrorState, Notice, PageHeader } from '../../../shared/ui/States.tsx';
import { useToast } from '../../../shared/ui/Toast.tsx';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { unitLabels, type Product } from '../../catalog/models/catalog.ts';
import { ProductAvatar } from '../../catalog/ui/ProductAvatar.tsx';
import { movementLabels, type Movement, type StockLevel } from '../models/inventory.ts';
import { inventoryRepository } from '../repository/inventoryRepository.ts';
import { useStock } from '../view-model/useStock.ts';

const levelBadge: Record<StockLevel, { tone: 'danger' | 'warning' | 'success' | 'neutral'; text: string }> = {
  out: { tone: 'danger', text: 'Agotado' },
  low: { tone: 'warning', text: 'Poco' },
  ok: { tone: 'success', text: 'Bien' },
  unknown: { tone: 'neutral', text: 'Sin ingresos' },
};

export function StockPage({ isOwner }: { isOwner: boolean }) {
  const vm = useStock();
  const toast = useToast();
  const [receiving, setReceiving] = useState(false);
  const [ledgerOf, setLedgerOf] = useState<Product | null>(null);
  return <>
    <PageHeader
      kicker="Bodega"
      title="Lo que hay en stock"
      actions={isOwner && <button className="button button-primary" type="button" onClick={() => setReceiving(true)}><Icon name="plus" size={18} />Recibir mercadería</button>}
    >{vm.lowCount > 0 ? `${vm.lowCount} productos están agotados o por acabarse.` : 'Las existencias se actualizan con cada venta, ingreso y merma.'}</PageHeader>
    <div className="toolbar">
      <label className="search-field"><Icon name="search" size={18} /><input type="search" placeholder="Buscar producto" aria-label="Buscar producto" value={vm.search} onChange={(event) => vm.setSearch(event.target.value)} /></label>
      <label className="switch"><input type="checkbox" checked={vm.onlyLow} onChange={(event) => vm.setOnlyLow(event.target.checked)} /><span>Solo lo que se acaba</span></label>
    </div>
    {vm.data.error && <ErrorState error={vm.data.error} onRetry={vm.data.reload} />}
    <div className="card table-card">
      {vm.data.firstLoad && <SkeletonRows rows={7} columns={4} />}
      {vm.data.data && vm.rows.length === 0 && <EmptyState icon="box" title={vm.data.data.products.length === 0 ? 'Todavía no hay productos' : 'Nada que mostrar con este filtro'} />}
      {vm.rows.length > 0 && <table className="data-table">
        <thead><tr><th scope="col">Producto</th><th scope="col" className="num">Existencia</th><th scope="col">Estado</th>{isOwner && <th scope="col"><span className="visually-hidden">Acciones</span></th>}</tr></thead>
        <tbody>
          {vm.rows.map(({ product, onHand, level }) => <tr key={product.productId}>
            <td><span className="cell-product"><ProductAvatar name={product.name} categoryCode={product.categoryCode} size="sm" /><span><strong>{product.name}</strong><small>{unitLabels[product.unitOfMeasure].long}</small></span></span></td>
            <td className="num"><strong>{onHand === undefined ? '—' : formatQuantity(onHand)}</strong> <small className="text-muted">{unitLabels[product.unitOfMeasure].short}</small></td>
            <td><Badge tone={levelBadge[level].tone}>{levelBadge[level].text}</Badge></td>
            {isOwner && <td className="cell-actions"><button className="button button-quiet button-small" type="button" onClick={() => setLedgerOf(product)}>Movimientos</button></td>}
          </tr>)}
        </tbody>
      </table>}
    </div>
    {receiving && vm.data.data && <ReceiveModal
      products={vm.data.data.products}
      onClose={() => setReceiving(false)}
      onDone={(lines) => { setReceiving(false); vm.data.reload(); toast('success', `Ingreso registrado: ${lines} ${lines === 1 ? 'producto' : 'productos'}.`); }}
    />}
    {ledgerOf && <LedgerModal product={ledgerOf} onClose={() => setLedgerOf(null)} />}
  </>;
}

type DraftLine = { key: string; productId: string; quantity: string; unitCost: string; expiresOn: string };
const emptyLine = (): DraftLine => ({ key: newId(), productId: '', quantity: '', unitCost: '', expiresOn: '' });

function ReceiveModal({ products, onClose, onDone }: { products: Product[]; onClose: () => void; onDone: (lines: number) => void }) {
  const [supplier, setSupplier] = useState('');
  const [lines, setLines] = useState<DraftLine[]>([emptyLine()]);
  const [error, setError] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const [attempt] = useState(newId);
  const update = (key: string, change: Partial<DraftLine>) => setLines((current) => current.map((line) => line.key === key ? { ...line, ...change } : line));

  async function submit(event: FormEvent) {
    event.preventDefault();
    const items = [];
    for (const [index, line] of lines.entries()) {
      const quantity = parseQuantity(line.quantity);
      const unitCostCents = parseCents(line.unitCost);
      if (!line.productId || quantity === null || unitCostCents === null) {
        setError(new Error(`Revisa la línea ${index + 1}: producto, cantidad y costo por unidad son obligatorios.`));
        return;
      }
      items.push({ productId: line.productId, quantity: toApiQuantity(quantity), unitCostCents, ...(line.expiresOn ? { expiresOn: line.expiresOn } : {}) });
    }
    setBusy(true); setError(null);
    try {
      await inventoryRepository.receive({ supplierReference: supplier.trim() || undefined, items }, attempt);
      onDone(items.length);
    } catch (cause) { setError(cause as Error); } finally { setBusy(false); }
  }

  return <Modal title="Recibir mercadería" open onClose={onClose} wide footer={<>
    <button className="button button-quiet" type="button" onClick={onClose}>Cancelar</button>
    <button className="button button-primary" type="submit" form="receive" disabled={busy}>{busy ? 'Guardando…' : 'Registrar ingreso'}</button>
  </>}>
    <form id="receive" className="form" onSubmit={submit}>
      <label className="field">Proveedor o número de factura (opcional)<input maxLength={120} value={supplier} onChange={(event) => setSupplier(event.target.value)} placeholder="Ej. Distribuidora Andina 001-245" /></label>
      {lines.map((line, index) => <fieldset className="line-card" key={line.key}>
        <legend>Producto {index + 1}</legend>
        <ProductPicker id={`receive-product-${line.key}`} label="Producto" products={products} value={line.productId} onChange={(productId) => update(line.key, { productId })} />
        <div className="field-row field-row-3">
          <label className="field">Cantidad<input inputMode="decimal" required value={line.quantity} onChange={(event) => update(line.key, { quantity: event.target.value })} placeholder="12" /></label>
          <label className="field">Costo por unidad<div className="money-input"><span aria-hidden="true">$</span><input inputMode="decimal" required value={line.unitCost} onChange={(event) => update(line.key, { unitCost: event.target.value })} placeholder="0.80" /></div></label>
          <label className="field">Vence (opcional)<input type="date" min={storeDay()} value={line.expiresOn} onChange={(event) => update(line.key, { expiresOn: event.target.value })} /></label>
        </div>
        {lines.length > 1 && <button className="link-button text-danger" type="button" onClick={() => setLines((current) => current.filter((item) => item.key !== line.key))}>Quitar esta línea</button>}
      </fieldset>)}
      <button className="button button-outline" type="button" onClick={() => setLines((current) => [...current, emptyLine()])} disabled={lines.length >= 100}><Icon name="plus" size={16} />Otro producto</button>
      {error && <Notice tone="danger">{error.message}</Notice>}
    </form>
  </Modal>;
}

function LedgerModal({ product, onClose }: { product: Product; onClose: () => void }) {
  const [extra, setExtra] = useState<Movement[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const first = useAsync(async (signal) => {
    const page = await inventoryRepository.kardex(product.productId, undefined, signal);
    setCursor(page.nextCursor);
    return page;
  }, [product.productId]);
  const [loading, setLoading] = useState(false);
  const movements = [...(first.data?.items ?? []), ...extra];
  async function more() {
    if (!cursor) return;
    setLoading(true);
    try { const page = await inventoryRepository.kardex(product.productId, cursor); setExtra((current) => [...current, ...page.items]); setCursor(page.nextCursor); }
    finally { setLoading(false); }
  }
  return <Modal title={`Kárdex · ${product.name}`} open onClose={onClose} wide>
    {first.error && <ErrorState error={first.error} onRetry={first.reload} />}
    {first.firstLoad && <SkeletonRows rows={5} columns={4} />}
    {first.data && <p className="kardex-balance">Existencia actual <strong>{formatQuantity(fromApiQuantity(first.data.onHand))} {unitLabels[product.unitOfMeasure].short}</strong></p>}
    {first.data && movements.length === 0 && <EmptyState icon="history" title="Sin movimientos todavía" />}
    {movements.length > 0 && <table className="data-table">
      <thead><tr><th scope="col">Fecha</th><th scope="col">Movimiento</th><th scope="col" className="num">Cantidad</th><th scope="col" className="num">Saldo</th><th scope="col" className="num">Costo</th></tr></thead>
      <tbody>{movements.map((movement) => {
        const delta = fromApiQuantity(movement.quantityDelta);
        return <tr key={movement.movementId}>
          <td title={formatDateTime(movement.occurredAt)}>{formatShortDate(movement.occurredAt)}</td>
          <td><Badge tone={movement.type === 'RECEIPT' ? 'success' : movement.type === 'WASTE' ? 'warning' : movement.type === 'SALE' ? 'info' : 'neutral'}>{movementLabels[movement.type]}</Badge></td>
          <td className={`num ${delta < 0 ? 'text-danger' : 'text-success'}`}>{delta > 0 ? '+' : '−'}{formatQuantity(Math.abs(delta))}</td>
          <td className="num">{formatQuantity(fromApiQuantity(movement.balanceAfter))}</td>
          <td className="num">{movement.unitCostCents === null ? '—' : formatCents(movement.unitCostCents)}</td>
        </tr>;
      })}</tbody>
    </table>}
    {cursor && <div className="list-foot"><button className="button button-quiet" type="button" disabled={loading} onClick={() => void more()}>{loading ? 'Cargando…' : 'Ver movimientos anteriores'}</button></div>}
  </Modal>;
}
