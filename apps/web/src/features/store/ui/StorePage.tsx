import { useEffect, useState, type FormEvent } from 'react';
import { ApiError, requestJson } from '../../../shared/api/client.ts';
import { Icon } from '../../../shared/ui/Icon.tsx';
import { SkeletonText } from '../../../shared/ui/Skeleton.tsx';
import { Badge, Notice, PageHeader } from '../../../shared/ui/States.tsx';
import { useToast } from '../../../shared/ui/Toast.tsx';
import { forgetStoreId, readStoreId, saveStoreId } from '../../../shared/view-model/useStoreId.ts';
import type { UserSession } from '../../../app/session.ts';

type Identity = { sub: string; tenant_id: string; roles: string[]; membership: { role: string; status: string } };
type Store = { id: string; commercialName: string; city: string; neighborhood: string; pickupEnabled: boolean; status: 'DRAFT' | 'ACTIVE' | string };

const storesBase = '/api/stores/api/v1/stores';

/** The AM-16 slice: Identity confirms the membership, Stores keeps the shop profile. */
export function StorePage({ user }: { user: UserSession }) {
  const toast = useToast();
  const [identity, setIdentity] = useState<Identity | null>(null);
  const [identityError, setIdentityError] = useState<string | null>(null);
  const [store, setStore] = useState<Store | null>(null);
  const [loading, setLoading] = useState(true);
  const [form, setForm] = useState({ commercialName: '', city: '', neighborhood: '', pickupEnabled: true });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const load = async () => {
      try { setIdentity(await requestJson<Identity>('/api/identity/api/v1/auth/me')); }
      catch (cause) {
        const apiError = cause as ApiError;
        setIdentityError(apiError.code === 'MEMBERSHIP_NOT_FOUND'
          ? 'Tu usuario existe, pero todavía no tiene una membresía activa en esta tienda.'
          : apiError.message);
      }
      const storedId = readStoreId();
      if (storedId) {
        try {
          const current = await requestJson<Store>(`${storesBase}/${encodeURIComponent(storedId)}`);
          setStore(current);
          setForm({ commercialName: current.commercialName, city: current.city, neighborhood: current.neighborhood, pickupEnabled: current.pickupEnabled });
        } catch { forgetStoreId(); }
      }
      setLoading(false);
    };
    void load();
  }, []);

  async function save(event: FormEvent) {
    event.preventDefault();
    setBusy(true); setError(null);
    try {
      const body = {
        ...form, commercialName: form.commercialName.trim(), city: form.city.trim(), neighborhood: form.neighborhood.trim(),
        openingHours: [{ dayOfWeek: 'MONDAY', opensAt: '09:00:00', closesAt: '18:00:00' }],
      };
      const saved = await requestJson<Store>(store ? `${storesBase}/${encodeURIComponent(store.id)}` : storesBase, { method: store ? 'PUT' : 'POST', body });
      setStore(saved); saveStoreId(saved.id);
      toast('success', store ? 'Perfil actualizado.' : 'Tienda creada como borrador. Actívala cuando esté lista.');
    } catch (cause) {
      const apiError = cause as ApiError;
      setError(apiError.status === 409 ? 'Ya existe una tienda para tu cuenta, pero este navegador no guardó su identificador.' : apiError.message);
    } finally { setBusy(false); }
  }

  async function activate() {
    if (!store) return;
    setBusy(true); setError(null);
    try { setStore(await requestJson<Store>(`${storesBase}/${encodeURIComponent(store.id)}/activate`, { method: 'POST' })); toast('success', '¡Tu tienda está activa!'); }
    catch (cause) { setError((cause as Error).message); } finally { setBusy(false); }
  }

  return <>
    <PageHeader kicker="Tu negocio" title="Mi tienda">El rótulo de tu tienda en VengaVeci: nombre, barrio y si aceptas pedidos para retirar.</PageHeader>
    <div className="split split-wide">
      <section className="card storefront">
        {loading ? <SkeletonText lines={6} /> : <form className="form" onSubmit={save}>
          <div className="card-head">
            <h2>{store ? store.commercialName : 'Crea el perfil de tu tienda'}</h2>
            {store && <Badge tone={store.status === 'ACTIVE' ? 'success' : 'warning'}>{store.status === 'ACTIVE' ? 'Activa' : 'Borrador'}</Badge>}
          </div>
          <label className="field">Nombre comercial<input required maxLength={120} placeholder="Ej. Víveres Doña Rosita" value={form.commercialName} onChange={(event) => setForm({ ...form, commercialName: event.target.value })} /></label>
          <div className="field-row">
            <label className="field">Ciudad<input required maxLength={100} placeholder="Quito" value={form.city} onChange={(event) => setForm({ ...form, city: event.target.value })} /></label>
            <label className="field">Barrio<input required maxLength={100} placeholder="La Magdalena" value={form.neighborhood} onChange={(event) => setForm({ ...form, neighborhood: event.target.value })} /></label>
          </div>
          <label className="switch switch-block"><input type="checkbox" checked={form.pickupEnabled} onChange={(event) => setForm({ ...form, pickupEnabled: event.target.checked })} /><span><strong>Pedidos para retirar</strong><small>Tus vecinos reservan y pasan a recoger.</small></span></label>
          {error && <Notice tone="danger">{error}</Notice>}
          <div className="form-actions">
            <button className="button button-primary" type="submit" disabled={busy}>{store ? 'Guardar cambios' : 'Crear tienda'}</button>
            {store?.status === 'DRAFT' && <button className="button button-accent" type="button" onClick={() => void activate()} disabled={busy}>Activar tienda</button>}
          </div>
        </form>}
      </section>
      <section className="card">
        <div className="card-head"><h2>Tu cuenta</h2><Icon name="user" /></div>
        {loading ? <SkeletonText lines={4} /> : <dl className="details">
          <dt>Usuario</dt><dd>{user.username}</dd>
          <dt>Correo</dt><dd>{user.email ?? '—'}</dd>
          <dt>Rol</dt><dd>{identity?.membership?.role === 'OWNER' ? 'Dueño' : identity?.membership?.role ?? 'Dueño'}</dd>
          <dt>Membresía</dt><dd>{identity ? <Badge tone={identity.membership.status === 'ACTIVE' ? 'success' : 'warning'}>{identity.membership.status === 'ACTIVE' ? 'Activa' : identity.membership.status}</Badge> : '—'}</dd>
        </dl>}
        {identityError && <Notice tone="warning">{identityError}</Notice>}
      </section>
    </div>
  </>;
}
