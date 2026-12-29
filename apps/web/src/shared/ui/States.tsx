import type { ReactNode } from 'react';
import { ApiError } from '../api/client.ts';
import { Icon, type IconName } from './Icon.tsx';

export function EmptyState({ icon = 'box', title, children, action }: {
  icon?: IconName; title: string; children?: ReactNode; action?: ReactNode;
}) {
  return <div className="empty-state">
    <span className="empty-icon"><Icon name={icon} size={28} /></span>
    <h3>{title}</h3>
    {children && <p>{children}</p>}
    {action}
  </div>;
}

export function ErrorState({ error, onRetry }: { error: Error; onRetry?: () => void }) {
  const reference = error instanceof ApiError && error.correlationId ? error.correlationId : undefined;
  return <div className="notice notice-danger" role="alert">
    <Icon name="alert" />
    <div>
      <strong>{error.message}</strong>
      {reference && <small>Referencia para soporte: {reference.slice(0, 8)}</small>}
    </div>
    {onRetry && <button className="button button-quiet" type="button" onClick={onRetry}><Icon name="refresh" size={16} />Reintentar</button>}
  </div>;
}

export function Notice({ tone = 'info', children }: { tone?: 'info' | 'success' | 'warning' | 'danger'; children: ReactNode }) {
  const icon: IconName = tone === 'success' ? 'check' : tone === 'info' ? 'sparkle' : 'alert';
  return <div className={`notice notice-${tone}`} role={tone === 'danger' ? 'alert' : 'status'}><Icon name={icon} /><div>{children}</div></div>;
}

export function Badge({ tone = 'neutral', children }: { tone?: 'neutral' | 'success' | 'warning' | 'danger' | 'info' | 'brand'; children: ReactNode }) {
  return <span className={`badge badge-${tone}`}>{children}</span>;
}

export function PageHeader({ kicker, title, children, actions }: {
  kicker?: string; title: string; children?: ReactNode; actions?: ReactNode;
}) {
  return <header className="page-header">
    <div>
      {kicker && <p className="kicker">{kicker}</p>}
      <h1>{title}</h1>
      {children && <p className="page-lead">{children}</p>}
    </div>
    {actions && <div className="page-actions">{actions}</div>}
  </header>;
}
