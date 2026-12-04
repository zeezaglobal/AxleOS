import { ReactNode } from 'react';
import { APP_VERSION as SHARED_APP_VERSION } from 'sharedLogic';
import { ROLE_NAMES } from '../api.ts';
import { EmptyState } from '../components/ui.tsx';
import { Workspace } from './useWorkspace.ts';

// The one version every AxleOS app shows — sharedLogic's APP_VERSION, same as Android and iOS.
const APP_VERSION = SHARED_APP_VERSION.get();

export interface Section<T extends string> {
  id: T;
  label: string;
  count?: number;
}

/** The frame every role's dashboard shares: top bar, branch picker, section tabs and messages. */
export function Shell<T extends string>(props: {
  ws: Workspace;
  title: string;
  sections: Section<T>[];
  active: T;
  onSelect: (id: T) => void;
  onLogout: () => void;
  children: ReactNode;
}) {
  const { ws } = props;
  const single = ws.branches.find((b) => b.id === ws.scope);
  return (
    <div className="app">
      <header className="topbar">
        <div className="brand"><img src="/axleos-icon.png" alt="" className="brand-icon" />AxleOS <span className="muted small">v{APP_VERSION}</span></div>
        <div className="dash-title">{props.title}</div>
        {ws.multiBranch ? (
          <select
            className="branch-select"
            value={ws.scope ?? ''}
            onChange={(e) => ws.setScope(e.target.value || null)}
            aria-label="Branch in view"
          >
            <option value="">All branches ({ws.branches.length})</option>
            {ws.branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
          </select>
        ) : (
          <div className="branch-name">{single?.name ?? ws.branches[0]?.name}</div>
        )}
        <div className="spacer" />
        <div className="who">
          <div>{ws.user.name}</div>
          <div className="muted small">{ROLE_NAMES[ws.user.role]}</div>
        </div>
        <button onClick={props.onLogout}>Sign out</button>
      </header>

      <nav className="tabs" aria-label="Sections">
        {props.sections.map((s) => (
          <button
            key={s.id}
            className={s.id === props.active ? 'tab active' : 'tab'}
            onClick={() => props.onSelect(s.id)}
            aria-current={s.id === props.active}
          >
            {s.label}
            {s.count !== undefined && <span className="count">{s.count}</span>}
          </button>
        ))}
        <div className="spacer" />
        {ws.loading && <span className="muted small">Loading…</span>}
        <button onClick={() => void ws.reload()} disabled={ws.loading}>Refresh</button>
      </nav>

      <main className="content">
        {ws.notice && <div className="notice" role="status">{ws.notice}</div>}
        {ws.error && (
          <div className="banner-error" role="alert">
            {ws.error} <button onClick={() => void ws.reload()}>Retry</button>
          </div>
        )}
        {ws.ready && ws.branches.length === 0 ? (
          <EmptyState title={ws.user.role === 'SUPER_ADMIN' ? 'No workshops yet' : "You're not in a branch yet"}>
            {ws.user.role === 'SUPER_ADMIN' ? 'Add the first workshop to get started.' : 'Ask your owner to add you to a branch.'}
          </EmptyState>
        ) : null}
        {/* Keyed by section, so switching sections replays the fade-in. */}
        <div key={props.active} className="section-fade">
          {props.children}
        </div>
      </main>
    </div>
  );
}
