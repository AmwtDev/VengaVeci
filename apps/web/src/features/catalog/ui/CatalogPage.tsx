import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../../../shared/api/client.ts';
import { centsToInput, formatCents, parseCents } from '../../../shared/lib/money.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { Modal } from '../../../shared/ui/Modal.tsx';
import { SkeletonTiles } from '../../../shared/ui/Skeleton.tsx';
import { Badge, EmptyState, ErrorState, Notice, PageHeader } from '../../../shared/ui/States.tsx';
import { useToast } from '../../../shared/ui/Toast.tsx';
import { useAsync } from '../../../shared/view-model/useAsync.ts';
import { statusLabels, unitLabels, type Category, type Product, type ProductTemplate, type UnitOfMeasure } from '../models/catalog.ts';
import { catalogRepository } from '../repository/catalogRepository.ts';
import { useCatalog } from '../view-model/useCatalog.ts';
import { PriceTag, ProductAvatar } from './ProductAvatar.tsx';

export function CatalogPage() {
  const vm = useCatalog();
  const toast = useToast();
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<Product | null>(null);
  const published = (vm.products.data ?? []).filter((product) => product.status === 'PUBLISHED').length;

  async function toggle(product: Product) {
    try {
      await vm.togglePublication(product);
      toast('success', product.status === 'PUBLISHED' ? `${product.name} salió de la venta.` : `${product.name} ya está a la venta.`);
    } catch (error) { toast('danger', (error as Error).message); }
  }

  return <>
    <PageHeader
      kicker="Lo que hay en percha"
      title="Catálogo"
      actions={<button className="button button-primary" type="button" onClick={() => setAdding(true)}><Icon name="plus" size={18} />Agregar producto</button>}
    >
      {vm.products.data ? `${vm.products.data.length} productos, ${published} a la venta en caja.` : 'Tus productos y sus precios.'}
    </PageHeader>

    <div className="toolbar">
      <label className="search-field">
        <Icon name="search" size={18} />
        <input type="search" placeholder="Buscar producto" value={vm.search} onChange={(event) => vm.setSearch(event.target.value)} aria-label="Buscar producto" />
      </label>
      <CategoryChips categories={vm.categories.data ?? []} selected={vm.category} onSelect={vm.setCategory} />
    </div>

    {vm.products.error && <ErrorState error={vm.products.error} onRetry={vm.products.reload} />}
    {vm.products.firstLoad && <SkeletonTiles count={8} />}
    {vm.products.data && vm.products.data.length === 0 && <EmptyState
      icon="tag"
      title="Todavía no hay nada en la percha"
      action={<button className="button button-primary" type="button" onClick={() => setAdding(true)}><Icon name="plus" size={18} />Agregar el primero</button>}
    >Empieza con las plantillas: leche, pan, huevos y más, solo pones tu precio.</EmptyState>}
    {vm.products.data && vm.products.data.length > 0 && vm.visible.length === 0 && <EmptyState icon="search" title="Nada coincide con la búsqueda" />}

    <div className="tile-grid">
      {vm.visible.map((product) => <article className="tile product-tile" key={product.productId}>
        <div className="tile-top">
          <ProductAvatar name={product.name} categoryCode={product.categoryCode} />
          <Badge tone={product.status === 'PUBLISHED' ? 'success' : 'neutral'}>{statusLabels[product.status]}</Badge>
        </div>
        <h3>{product.name}</h3>
        <p className="tile-meta">{vm.categoryName(product.categoryCode)} · {unitLabels[product.unitOfMeasure].long}</p>
        <PriceTag cents={formatCents(product.priceCents)} unit={unitLabels[product.unitOfMeasure].short} />
        <div className="tile-actions">
          <button className="button button-quiet button-small" type="button" onClick={() => setEditing(product)}>Editar</button>
          <button
            className={`button button-small ${product.status === 'PUBLISHED' ? 'button-outline' : 'button-accent'}`}
            type="button"
            disabled={vm.pending === product.productId}
            onClick={() => void toggle(product)}
          >{product.status === 'PUBLISHED' ? 'Quitar de venta' : 'Poner a la venta'}</button>
        </div>
      </article>)}
    </div>

    {adding && <AddProductModal
      categories={vm.categories.data ?? []}
      onClose={() => setAdding(false)}
      onCreate={async (body) => {
        const product = await vm.create(body);
        toast('success', `${product.name} quedó como borrador. Ponlo a la venta cuando quieras.`);
        setAdding(false);
      }}
    />}
    {editing && <EditProductModal
      product={editing}
      categories={vm.categories.data ?? []}
      onClose={() => setEditing(null)}
      onSave={async (body) => {
        await vm.update(editing, body);
        toast('success', 'Cambios guardados.');
        setEditing(null);
      }}
    />}
  </>;
}

export function CategoryChips({ categories, selected, onSelect }: {
  categories: Category[]; selected: string | null; onSelect: (code: string | null) => void;
}) {
  if (categories.length === 0) return null;
  return <div className="chips" role="group" aria-label="Categorías">
    <button type="button" className={`chip ${selected === null ? 'is-selected' : ''}`} aria-pressed={selected === null} onClick={() => onSelect(null)}>Todo</button>
    {categories.map((category) => <button
      type="button"
      key={category.code}
      className={`chip ${selected === category.code ? 'is-selected' : ''}`}
      aria-pressed={selected === category.code}
      onClick={() => onSelect(selected === category.code ? null : category.code)}
    >{category.name}</button>)}
  </div>;
}

function PriceInput({ value, onChange, id }: { value: string; onChange: (value: string) => void; id: string }) {
  const invalid = value !== '' && parseCents(value) === null;
  return <div className="money-input">
    <span aria-hidden="true">$</span>
    <input id={id} inputMode="decimal" required placeholder="0.00" value={value} onChange={(event) => onChange(event.target.value)} aria-invalid={invalid} />
  </div>;
}

function AddProductModal({ categories, onClose, onCreate }: {
  categories: Category[];
  onClose: () => void;
  onCreate: (body: Parameters<typeof catalogRepository.create>[0]) => Promise<void>;
}) {
  const [mode, setMode] = useState<'template' | 'own'>('template');
  const [category, setCategory] = useState<string | null>(categories[0]?.code ?? null);
  const templates = useAsync((signal) => catalogRepository.templates(category ?? undefined, signal), [category]);
  const [template, setTemplate] = useState<ProductTemplate | null>(null);
  const [price, setPrice] = useState('');
  const [own, setOwn] = useState({ name: '', categoryCode: categories[0]?.code ?? '', unitOfMeasure: 'UNIT' as UnitOfMeasure, description: '' });
  const [error, setError] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => { if (!category && categories[0]) setCategory(categories[0].code); }, [categories, category]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const priceCents = parseCents(price);
    if (priceCents === null) { setError(new Error('Escribe el precio con hasta dos decimales, por ejemplo 1.25.')); return; }
    setBusy(true); setError(null);
    try {
      await onCreate(mode === 'template' && template
        ? { templateId: template.templateId, priceCents }
        : { name: own.name.trim(), categoryCode: own.categoryCode, unitOfMeasure: own.unitOfMeasure, description: own.description.trim() || undefined, priceCents });
    } catch (cause) {
      setError(cause instanceof ApiError && cause.details.length ? new Error(`${cause.message} (${cause.details.join(', ')})`) : cause as Error);
    } finally { setBusy(false); }
  }

  const canSubmit = !busy && price !== '' && (mode === 'own' ? own.name.trim() !== '' && own.categoryCode !== '' : template !== null);
  return <Modal title="Agregar producto" open onClose={onClose} wide footer={<>
    <button className="button button-quiet" type="button" onClick={onClose}>Cancelar</button>
    <button className="button button-primary" type="submit" form="add-product" disabled={!canSubmit}>{busy ? 'Guardando…' : 'Guardar borrador'}</button>
  </>}>
    <div className="segmented" role="tablist" aria-label="Cómo agregar">
      <button role="tab" type="button" aria-selected={mode === 'template'} className={mode === 'template' ? 'is-selected' : ''} onClick={() => setMode('template')}>Desde plantilla</button>
      <button role="tab" type="button" aria-selected={mode === 'own'} className={mode === 'own' ? 'is-selected' : ''} onClick={() => setMode('own')}>Producto propio</button>
    </div>
    <form id="add-product" className="form" onSubmit={submit}>
      {mode === 'template' ? <>
        <CategoryChips categories={categories} selected={category} onSelect={(code) => { setCategory(code); setTemplate(null); }} />
        {templates.firstLoad && <SkeletonTiles count={6} />}
        {templates.error && <ErrorState error={templates.error} onRetry={templates.reload} />}
        {templates.data && templates.data.length === 0 && <EmptyState icon="search" title="Esta categoría no tiene plantillas" />}
        <div className="template-grid" role="radiogroup" aria-label="Plantillas">
          {(templates.data ?? []).map((item) => <button
            key={item.templateId}
            type="button"
            role="radio"
            aria-checked={template?.templateId === item.templateId}
            className={`template ${template?.templateId === item.templateId ? 'is-selected' : ''}`}
            onClick={() => setTemplate(item)}
          >
            <ProductAvatar name={item.name} categoryCode={item.categoryCode} size="sm" />
            <span><strong>{item.name}</strong><small>{unitLabels[item.unitOfMeasure].long}</small></span>
          </button>)}
        </div>
      </> : <>
        <label className="field">Nombre<input required maxLength={120} value={own.name} onChange={(event) => setOwn({ ...own, name: event.target.value })} placeholder="Ej. Bolón de verde" /></label>
        <div className="field-row">
          <label className="field">Categoría<select value={own.categoryCode} onChange={(event) => setOwn({ ...own, categoryCode: event.target.value })}>
            {categories.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
          </select></label>
          <label className="field">Se vende por<select value={own.unitOfMeasure} onChange={(event) => setOwn({ ...own, unitOfMeasure: event.target.value as UnitOfMeasure })}>
            {Object.entries(unitLabels).map(([value, label]) => <option key={value} value={value}>{label.long}</option>)}
          </select></label>
        </div>
        <label className="field">Descripción (opcional)<input maxLength={500} value={own.description} onChange={(event) => setOwn({ ...own, description: event.target.value })} /></label>
      </>}
      <label className="field field-price" htmlFor="add-price">Tu precio<PriceInput id="add-price" value={price} onChange={setPrice} /></label>
      {error && <Notice tone="danger">{error.message}</Notice>}
    </form>
  </Modal>;
}

function EditProductModal({ product, categories, onClose, onSave }: {
  product: Product; categories: Category[]; onClose: () => void;
  onSave: (body: Parameters<typeof catalogRepository.update>[1]) => Promise<void>;
}) {
  const [form, setForm] = useState({ name: product.name, price: centsToInput(product.priceCents), categoryCode: product.categoryCode, unitOfMeasure: product.unitOfMeasure });
  const [error, setError] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  async function submit(event: FormEvent) {
    event.preventDefault();
    const priceCents = parseCents(form.price);
    if (priceCents === null) { setError(new Error('Escribe el precio con hasta dos decimales, por ejemplo 1.25.')); return; }
    const body: Parameters<typeof catalogRepository.update>[1] = {};
    if (form.name.trim() !== product.name) body.name = form.name.trim();
    if (priceCents !== product.priceCents) body.priceCents = priceCents;
    if (form.categoryCode !== product.categoryCode) body.categoryCode = form.categoryCode;
    if (form.unitOfMeasure !== product.unitOfMeasure) body.unitOfMeasure = form.unitOfMeasure;
    if (Object.keys(body).length === 0) { onClose(); return; }
    setBusy(true); setError(null);
    try { await onSave(body); } catch (cause) { setError(cause as Error); } finally { setBusy(false); }
  }
  return <Modal title={`Editar ${product.name}`} open onClose={onClose} footer={<>
    <button className="button button-quiet" type="button" onClick={onClose}>Cancelar</button>
    <button className="button button-primary" type="submit" form="edit-product" disabled={busy}>{busy ? 'Guardando…' : 'Guardar cambios'}</button>
  </>}>
    <form id="edit-product" className="form" onSubmit={submit}>
      <label className="field">Nombre<input required maxLength={120} value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label>
      <div className="field-row">
        <label className="field">Categoría<select value={form.categoryCode} onChange={(event) => setForm({ ...form, categoryCode: event.target.value })}>
          {categories.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
        </select></label>
        <label className="field">Se vende por<select value={form.unitOfMeasure} onChange={(event) => setForm({ ...form, unitOfMeasure: event.target.value as UnitOfMeasure })}>
          {Object.entries(unitLabels).map(([value, label]) => <option key={value} value={value}>{label.long}</option>)}
        </select></label>
      </div>
      <label className="field field-price" htmlFor="edit-price">Precio<PriceInput id="edit-price" value={form.price} onChange={(price) => setForm({ ...form, price })} /></label>
      {product.status === 'PUBLISHED' && <Notice tone="info">El nuevo precio vale desde la próxima venta en caja.</Notice>}
      {error && <Notice tone="danger">{error.message}</Notice>}
    </form>
  </Modal>;
}
