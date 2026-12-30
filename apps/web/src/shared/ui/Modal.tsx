import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Icon } from './Icon.tsx';

/** Native <dialog>, so focus trapping and Escape come from the browser. */
export function Modal({ title, open, onClose, children, footer, wide = false }: {
  title: string; open: boolean; onClose: () => void; children: ReactNode; footer?: ReactNode; wide?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  // Each dialog needs its own title id: a page can hold several, and a shared id names them all after the first.
  const titleId = useId();
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);
  return <dialog ref={ref} className={`modal ${wide ? 'modal-wide' : ''}`} onClose={onClose} aria-labelledby={titleId}>
    <div className="modal-head">
      <h2 id={titleId}>{title}</h2>
      <button className="icon-button" type="button" onClick={onClose} aria-label="Cerrar"><Icon name="close" /></button>
    </div>
    <div className="modal-body">{children}</div>
    {footer && <div className="modal-foot">{footer}</div>}
  </dialog>;
}
