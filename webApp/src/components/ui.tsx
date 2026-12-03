import { CSSProperties, ReactNode, useEffect, useRef } from 'react';

export function Field(props: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  type?: string;
  hint?: string;
  autoFocus?: boolean;
  autoComplete?: string;
  required?: boolean;
  inputMode?: 'text' | 'tel' | 'email' | 'numeric';
  style?: CSSProperties;
}) {
  return (
    <label className="field">
      <span className="field-label">{props.label}</span>
      <input
        type={props.type ?? 'text'}
        value={props.value}
        onChange={(e) => props.onChange(e.target.value)}
        autoFocus={props.autoFocus}
        autoComplete={props.autoComplete}
        required={props.required}
        inputMode={props.inputMode}
        style={props.style}
      />
      {props.hint && <span className="field-hint">{props.hint}</span>}
    </label>
  );
}

export function ErrorText({ error }: { error: string | null }) {
  return error ? <p className="error" role="alert">{error}</p> : null;
}

export function SubmitButton({ busy, children }: { busy: boolean; children: ReactNode }) {
  return (
    <button type="submit" className="primary" disabled={busy}>
      {busy ? 'Please wait…' : children}
    </button>
  );
}

/** A centered dialog; Escape or the backdrop closes it unless [busy]. */
export function Modal(props: { title: string; subtitle?: string; onClose: () => void; busy?: boolean; children: ReactNode }) {
  const { onClose, busy } = props;
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !busy) onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose, busy]);
  return (
    <div className="backdrop" onMouseDown={(e) => e.target === e.currentTarget && !busy && onClose()}>
      <div className="modal" role="dialog" aria-modal="true" aria-label={props.title} ref={ref}>
        <h2>{props.title}</h2>
        {props.subtitle && <p className="muted">{props.subtitle}</p>}
        {props.children}
      </div>
    </div>
  );
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <h3>{title}</h3>
      {children && <p className="muted">{children}</p>}
    </div>
  );
}
