import { useRef, useState, type FormEvent } from 'react';
import { newId } from '../../../shared/api/client.ts';
import { formatDateTime } from '../../../shared/lib/dates.ts';
import { formatQuantity, fromApiQuantity, parseQuantity, toApiQuantity } from '../../../shared/lib/quantity.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { Modal } from '../../../shared/ui/Modal.tsx';
import { ProductPicker } from '../../../shared/ui/ProductPicker.tsx';
import { Skeleton, SkeletonRows } from '../../../shared/ui/Skeleton.tsx';
import { Badge, EmptyState, ErrorState, Notice, PageHeader } from '../../../shared/ui/States.tsx';
import { useToast } from '../../../shared/ui/Toast.tsx';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { readStoreId } from '../../../shared/view-model/useStoreId.ts';
import type { Product } from '../../catalog/models/catalog.ts';
import { catalogRepository } from '../../catalog/repository/catalogRepository.ts';
import { evidenceProblem, wasteReasonLabels, type WasteReason, type WasteRecord, EVIDENCE_TYPES } from '../models/waste.ts';
import { wasteRepository } from '../repository/wasteRepository.ts';

export function WastePage() {
  const toast = useToast();
  const products = useAsync((signal) => catalogRepository.products({}, signal), []);
  const [records, setRecords] = useState<WasteRecord[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const first = useAsync(async (signal) => {
    const page = await wasteRepository.waste({}, signal);
    setRecords(page.items);
    setCursor(page.nextCursor);
    return page;
  }, []);
  const [recording, setRecording] = useState(false);
  const [photosOf, setPhotosOf] = useState<WasteRecord | null>(null);
  const name = (productId: string) => products.data?.find((product) => product.productId === productId)?.name ?? 'Producto';

  async function more() {
    if (!cursor) return;
    const page = await wasteRepository.waste({ cursor });
    setRecords((current) => [...current, ...page.items]);
    setCursor(page.nextCursor);
  }

  return <>
    <PageHeader kicker="Lo que se perdió" title="Mermas" actions={<button className="button button-primary" type="button" onClick={() => setRecording(true)} disabled={!products.data}><Icon name="plus" size={18} />Registrar merma</button>}>
      Anota lo caducado o dañado. La bodega lo descuenta sola y puedes adjuntar fotos como respaldo.
    </PageHeader>
    {first.error && <ErrorState error={first.error} onRetry={first.reload} />}
    <div className="card table-card">
      {first.firstLoad && <SkeletonRows rows={5} columns={3} />}
      {first.data && records.length === 0 && <EmptyState icon="alert" title="Sin mermas registradas">Ojalá siga así.</EmptyState>}
      {records.length > 0 && <ul className="row-list">
        {records.map((record) => <li key={record.wasteId}>
          <div className="row row-static">
            <span className="row-main">
              <strong>{formatDateTime(record.occurredAt)}</strong>
              <small>{record.items.map((item) => `${name(item.productId)} × ${formatQuantity(fromApiQuantity(item.quantity))}`).join(' · ')}</small>
              <span className="row-badges">{[...new Set(record.items.map((item) => item.reason))].map((reason) => <Badge key={reason} tone="warning">{wasteReasonLabels[reason]}</Badge>)}</span>
              {record.note && <small className="text-muted">“{record.note}”</small>}
            </span>
            <button className="button button-quiet button-small" type="button" onClick={() => setPhotosOf(record)}><Icon name="camera" size={16} />Fotos</button>
          </div>
        </li>)}
      </ul>}
      {cursor && <div className="list-foot"><button className="button button-quiet" type="button" onClick={() => void more()}>Ver mermas anteriores</button></div>}
    </div>
    {recording && products.data && <RecordWasteModal
      products={products.data}
      onClose={() => setRecording(false)}
      onDone={(record) => {
        setRecording(false);
        setRecords((current) => [record, ...current]);
        toast('success', 'Merma registrada. La bodega la descuenta en unos segundos.');
        setPhotosOf(record);
      }}
    />}
    {photosOf && <PhotosModal record={photosOf} onClose={() => setPhotosOf(null)} />}
  </>;
}

type DraftItem = { key: string; productId: string; quantity: string; reason: WasteReason };
const emptyItem = (): DraftItem => ({ key: newId(), productId: '', quantity: '', reason: 'EXPIRED' });

function RecordWasteModal({ products, onClose, onDone }: { products: Product[]; onClose: () => void; onDone: (record: WasteRecord) => void }) {
  const [items, setItems] = useState<DraftItem[]>([emptyItem()]);
  const [note, setNote] = useState('');
  const [error, setError] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const [attempt] = useState(newId);
  const update = (key: string, change: Partial<DraftItem>) => setItems((current) => current.map((item) => item.key === key ? { ...item, ...change } : item));

  async function submit(event: FormEvent) {
    event.preventDefault();
    const body = [];
    for (const [index, item] of items.entries()) {
      const quantity = parseQuantity(item.quantity);
      if (!item.productId || quantity === null) { setError(new Error(`Revisa la línea ${index + 1}: elige el producto y escribe la cantidad.`)); return; }
      body.push({ productId: item.productId, quantity: toApiQuantity(quantity), reason: item.reason });
    }
    setBusy(true); setError(null);
    try {
      const storeId = readStoreId();
      onDone(await wasteRepository.createWaste({ ...(storeId ? { storeId } : {}), note: note.trim() || undefined, items: body }, attempt));
    } catch (cause) { setError(cause as Error); } finally { setBusy(false); }
  }

  return <Modal title="Registrar merma" open onClose={onClose} wide footer={<>
    <button className="button button-quiet" type="button" onClick={onClose}>Cancelar</button>
    <button className="button button-primary" type="submit" form="waste" disabled={busy}>{busy ? 'Guardando…' : 'Registrar'}</button>
  </>}>
    <form id="waste" className="form" onSubmit={submit}>
      {items.map((item, index) => <fieldset className="line-card" key={item.key}>
        <legend>Producto {index + 1}</legend>
        <ProductPicker id={`waste-product-${item.key}`} label="Producto" products={products} value={item.productId} onChange={(productId) => update(item.key, { productId })} />
        <div className="field-row">
          <label className="field">Cantidad<input inputMode="decimal" required value={item.quantity} onChange={(event) => update(item.key, { quantity: event.target.value })} placeholder="2" /></label>
          <label className="field">Motivo<select value={item.reason} onChange={(event) => update(item.key, { reason: event.target.value as WasteReason })}>
            {Object.entries(wasteReasonLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
        </div>
        {items.length > 1 && <button className="link-button text-danger" type="button" onClick={() => setItems((current) => current.filter((other) => other.key !== item.key))}>Quitar esta línea</button>}
      </fieldset>)}
      <button className="button button-outline" type="button" onClick={() => setItems((current) => [...current, emptyItem()])} disabled={items.length >= 100}><Icon name="plus" size={16} />Otro producto</button>
      <label className="field">Nota (opcional)<input maxLength={200} value={note} onChange={(event) => setNote(event.target.value)} placeholder="Ej. Se cortó la luz y se dañaron los lácteos" /></label>
      {error && <Notice tone="danger">{error.message}</Notice>}
    </form>
  </Modal>;
}

function PhotosModal({ record, onClose }: { record: WasteRecord; onClose: () => void }) {
  const photos = useAsync((signal) => wasteRepository.evidence(record.wasteId, signal), [record.wasteId]);
  const input = useRef<HTMLInputElement>(null);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const toast = useToast();
  const attached = photos.data?.length ?? 0;

  async function upload(file: File | undefined) {
    if (!file) return;
    const problem = evidenceProblem(file, attached);
    if (problem) { setError(new Error(problem)); return; }
    setUploading(true); setError(null);
    try {
      await wasteRepository.attachPhoto(record.wasteId, file);
      toast('success', 'Foto guardada.');
      photos.reload();
    } catch (cause) { setError(cause as Error); } finally {
      setUploading(false);
      if (input.current) input.current.value = '';
    }
  }

  return <Modal title="Fotos de la merma" open onClose={onClose} wide footer={<>
    <input ref={input} className="visually-hidden" type="file" accept={EVIDENCE_TYPES.join(',')} capture="environment" onChange={(event) => void upload(event.target.files?.[0])} id="photo-input" />
    <span className="text-muted">{attached} de 5 fotos · JPG, PNG o WebP de hasta 10 MB</span>
    <button className="button button-primary" type="button" onClick={() => input.current?.click()} disabled={uploading || attached >= 5 || !photos.data}><Icon name="camera" size={18} />{uploading ? 'Subiendo…' : 'Tomar o subir foto'}</button>
  </>}>
    {photos.error && <ErrorState error={photos.error} onRetry={photos.reload} />}
    {error && <Notice tone="danger">{error.message}</Notice>}
    <div className="photo-grid">
      {photos.firstLoad && Array.from({ length: 3 }, (_, index) => <Skeleton key={index} height={140} radius={14} />)}
      {uploading && <Skeleton height={140} radius={14} />}
      {(photos.data ?? []).map((photo) => photo.downloadUrl
        ? <a key={photo.evidenceId} className="photo" href={photo.downloadUrl} target="_blank" rel="noreferrer noopener"><img src={photo.downloadUrl} alt="Foto de la merma" loading="lazy" /></a>
        : <div key={photo.evidenceId} className="photo photo-pending"><Icon name="camera" /><small>Subida sin terminar</small></div>)}
    </div>
    {photos.data && attached === 0 && !uploading && <EmptyState icon="camera" title="Sin fotos todavía">Una foto del producto dañado ayuda a cuadrar con el proveedor.</EmptyState>}
    <p className="text-muted small">Los enlaces de las fotos duran 5 minutos; si una no carga, cierra y vuelve a abrir.</p>
  </Modal>;
}
