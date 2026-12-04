import { ReactNode, useMemo, useState } from 'react';
import { canResetPassword, Customer, formatRupees, Job, JOB_STAGE_LABELS, Role, ROLE_NAMES, statusLabel, User, Vehicle, VehicleStatus } from '../api.ts';
import { EmptyState } from '../components/ui.tsx';
import { AssignMechanic, EditCustomer, ResetPassword, SetCustomerPassword, UpdateStatus } from './forms.tsx';
import { since, startOfWeek, Workspace } from './useWorkspace.ts';

const dash = <span className="muted">—</span>;
const digitsOf = (s: string) => s.replace(/\D/g, '');
const plateOf = (s: string) => s.replace(/[\s.-]/g, '').toUpperCase();

export function StatCard(props: { label: string; value: number | string; hint?: string; onClick?: () => void }) {
  const body = (
    <>
      <span className="stat-value">{props.value}</span>
      <span className="muted">{props.label}</span>
      {props.hint && <span className="stat-hint">{props.hint}</span>}
    </>
  );
  return props.onClick
    ? <button className="stat" onClick={props.onClick}>{body}</button>
    : <div className="stat">{body}</div>;
}

export function Stats({ children }: { children: ReactNode }) {
  return <div className="stats">{children}</div>;
}

export function SectionHeader(props: { title: string; subtitle?: string; action?: ReactNode; children?: ReactNode }) {
  return (
    <div className="section-header">
      <div>
        <h1>{props.title}</h1>
        {props.subtitle && <p className="muted subtitle">{props.subtitle}</p>}
      </div>
      {props.children}
      <div className="spacer" />
      {props.action}
    </div>
  );
}

function Search(props: { value: string; onChange: (v: string) => void; placeholder: string; big?: boolean; autoFocus?: boolean }) {
  return (
    <input
      className={props.big ? 'search big' : 'search'}
      type="search"
      placeholder={props.placeholder}
      aria-label={props.placeholder}
      value={props.value}
      autoFocus={props.autoFocus}
      onChange={(e) => props.onChange(e.target.value)}
    />
  );
}

// ---- Matching, shared by the tables and the lookup panel ----

function matchCustomer(c: Customer, query: string): boolean {
  const text = query.trim().toLowerCase();
  const digits = digitsOf(query);
  return !text || c.name.toLowerCase().includes(text) || c.email.includes(text) || (digits.length >= 3 && c.phone.includes(digits));
}

function matchVehicle(v: Vehicle, query: string): boolean {
  const text = query.trim().toLowerCase();
  return !text ||
    v.registrationNumber.includes(plateOf(query)) ||
    `${v.make} ${v.model}`.toLowerCase().includes(text) ||
    v.customerName.toLowerCase().includes(text);
}

// ---- Team ----

type StatusFilter = 'all' | 'active' | 'deactivated';

/**
 * The team list. With [filterable], a bar above it narrows the list by name or email, role,
 * branch (when branches are shown) and active or deactivated.
 */
export function TeamTable({ ws, members, showBranch, filterable }: { ws: Workspace; members: User[]; showBranch: boolean; filterable?: boolean }) {
  const [query, setQuery] = useState('');
  const [role, setRole] = useState<Role | ''>('');
  const [branch, setBranch] = useState('');
  const [status, setStatus] = useState<StatusFilter>('all');
  const [resetting, setResetting] = useState<User | null>(null);
  const canReset = (m: User) => canResetPassword(ws.user, m);
  const anyResettable = members.some(canReset);

  // Only offer roles and branches someone on the list actually has.
  const roles = useMemo(() => (Object.keys(ROLE_NAMES) as Role[]).filter((r) => members.some((m) => m.role === r)), [members]);
  const branchIds = useMemo(() => [...new Set(members.flatMap((m) => m.branchIds))], [members]);

  const rows = useMemo(() => {
    const text = query.trim().toLowerCase();
    return members.filter((m) =>
      (!text || m.name.toLowerCase().includes(text) || m.email.toLowerCase().includes(text)) &&
      (!role || m.role === role) &&
      (!branch || m.branchIds.includes(branch)) &&
      (status === 'all' || m.active === (status === 'active')));
  }, [members, query, role, branch, status]);

  if (members.length === 0) return <EmptyState title="No team members yet" />;
  const filtered = query !== '' || role !== '' || branch !== '' || status !== 'all';
  const clear = () => { setQuery(''); setRole(''); setBranch(''); setStatus('all'); };

  return (
    <>
      {filterable && (
        <div className="toolbar filters">
          <Search value={query} onChange={setQuery} placeholder="Search name or email" />
          <select value={role} onChange={(e) => setRole(e.target.value as Role | '')} aria-label="Role">
            <option value="">All roles</option>
            {roles.map((r) => <option key={r} value={r}>{ROLE_NAMES[r]}</option>)}
          </select>
          {showBranch && branchIds.length > 1 && (
            <select value={branch} onChange={(e) => setBranch(e.target.value)} aria-label="Branch">
              <option value="">All branches</option>
              {branchIds.map((id) => <option key={id} value={id}>{ws.branchName(id)}</option>)}
            </select>
          )}
          <select value={status} onChange={(e) => setStatus(e.target.value as StatusFilter)} aria-label="Status">
            <option value="all">Any status</option>
            <option value="active">Active</option>
            <option value="deactivated">Deactivated</option>
          </select>
          {filtered && (
            <>
              <span className="muted small">{rows.length} of {members.length}</span>
              <button onClick={clear}>Clear</button>
            </>
          )}
        </div>
      )}
      {rows.length === 0 ? <EmptyState title="No one matches these filters" /> : (
        <table>
          <thead>
            <tr><th>Name</th><th>Email</th><th>Role</th>{showBranch && <th>Branch</th>}<th>Status</th>{anyResettable && <th />}</tr>
          </thead>
          <tbody>
            {rows.map((m) => (
              <tr key={m.id}>
                <td>{m.name}{m.id === ws.user.id && <span className="muted"> (you)</span>}</td>
                <td>{m.email}</td>
                <td><span className="tag">{ROLE_NAMES[m.role]}</span></td>
                {showBranch && <td>{m.branchIds.length ? m.branchIds.map(ws.branchName).join(', ') : dash}</td>}
                <td>{m.active ? 'Active' : <span className="error-text">Deactivated</span>}</td>
                {anyResettable && (
                  <td className="right">{canReset(m) && <button onClick={() => setResetting(m)}>Reset password</button>}</td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {resetting && <ResetPassword ws={ws} member={resetting} onClose={() => setResetting(null)} />}
    </>
  );
}

/** Head count per role, e.g. "2 Mechanics · 1 Front Desk". */
export function RoleSummary({ members }: { members: User[] }) {
  const counts = new Map<Role, number>();
  members.filter((m) => m.active).forEach((m) => counts.set(m.role, (counts.get(m.role) ?? 0) + 1));
  if (counts.size === 0) return <p className="muted">No one on the team yet.</p>;
  return (
    <div className="chips">
      {[...counts.entries()].map(([role, n]) => (
        <span key={role} className="chip"><strong>{n}</strong> {ROLE_NAMES[role]}</span>
      ))}
    </div>
  );
}

// ---- Customers ----

export function CustomersTable(props: {
  ws: Workspace;
  showBranch: boolean;
  onAddVehicle?: (customerId: string) => void;
  limit?: number;
  searchable?: boolean;
}) {
  const [query, setQuery] = useState('');
  const [editing, setEditing] = useState<Customer | null>(null);
  const [settingPassword, setSettingPassword] = useState<Customer | null>(null);
  const canEdit = props.ws.can('CUSTOMER_CREATE');
  const canSetPassword = props.ws.can('CUSTOMER_SET_PASSWORD');
  const matches = useMemo(() => props.ws.customers.filter((c) => matchCustomer(c, query)), [props.ws.customers, query]);
  const rows = props.limit ? matches.slice(0, props.limit) : matches;
  return (
    <>
      {props.searchable && <div className="toolbar"><Search value={query} onChange={setQuery} placeholder="Search name, mobile or email" /></div>}
      {props.ws.customers.length === 0 ? (
        <EmptyState title="No customers yet">Customers sign in to the AxleOS app with the email you record here.</EmptyState>
      ) : rows.length === 0 ? <EmptyState title="No matches" /> : (
        <table>
          <thead>
            <tr><th>Name</th><th>Mobile</th>{props.showBranch && <th>Branch</th>}<th>Vehicles</th><th>Added</th><th /></tr>
          </thead>
          <tbody>
            {rows.map((c) => (
              <tr key={c.id}>
                <td>
                  {c.name}
                  {c.email ? <div className="muted small">{c.email}</div> : <div className="small warn-text">No email: can't use the app</div>}
                </td>
                <td className="mono">{c.phone}</td>
                {props.showBranch && <td>{props.ws.branchName(c.branchId)}</td>}
                <td>{c.vehicleCount}</td>
                <td className="muted">{formatDate(c.createdAt)}</td>
                <td className="right">
                  {canEdit && <button onClick={() => setEditing(c)}>{c.email ? 'Edit' : 'Add email'}</button>}
                  {canSetPassword && c.email && <button onClick={() => setSettingPassword(c)}>App password</button>}
                  {props.onAddVehicle && <button onClick={() => props.onAddVehicle!(c.id)}>+ Vehicle</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {editing && <EditCustomer ws={props.ws} customer={editing} onClose={() => setEditing(null)} />}
      {settingPassword && <SetCustomerPassword ws={props.ws} customer={settingPassword} onClose={() => setSettingPassword(null)} />}
    </>
  );
}

// ---- Vehicles ----

export function VehiclesTable(props: { ws: Workspace; showBranch: boolean; vehicles?: Vehicle[]; limit?: number; searchable?: boolean; empty?: string }) {
  const [query, setQuery] = useState('');
  const source = props.vehicles ?? props.ws.vehicles;
  const matches = useMemo(() => source.filter((v) => matchVehicle(v, query)), [source, query]);
  const rows = props.limit ? matches.slice(0, props.limit) : matches;
  return (
    <>
      {props.searchable && <div className="toolbar"><Search value={query} onChange={setQuery} placeholder="Search plate, model or owner" /></div>}
      {source.length === 0 ? <EmptyState title={props.empty ?? 'No vehicles yet'} />
        : rows.length === 0 ? <EmptyState title="No matches" />
        : <VehicleRows ws={props.ws} vehicles={rows} showBranch={props.showBranch} />}
    </>
  );
}

function VehicleRows({ ws, vehicles, showBranch }: { ws: Workspace; vehicles: Vehicle[]; showBranch: boolean }) {
  const [updating, setUpdating] = useState<Vehicle | null>(null);
  const [assigning, setAssigning] = useState<Vehicle | null>(null);
  const canUpdate = ws.can('VEHICLE_UPDATE_STATUS');
  const canAssign = ws.can('JOB_ASSIGN');
  return (
    <>
      <table>
        <thead>
          <tr>
            <th>Registration</th><th>Vehicle</th><th>Status</th><th>Mechanic</th><th>Owner</th>{showBranch && <th>Branch</th>}<th>Added</th>
            {(canUpdate || canAssign) && <th />}
          </tr>
        </thead>
        <tbody>
          {vehicles.map((v) => (
            <tr key={v.id}>
              <td className="mono plate">{v.registrationNumber}</td>
              <td>{v.make} {v.model}{v.year ? ` · ${v.year}` : ''}{v.color && <span className="muted"> · {v.color}</span>}</td>
              <td>
                <StatusBadge status={v.status} />
                {v.statusNote && <div className="muted small status-note" title={v.statusNote}>{v.statusNote}</div>}
              </td>
              <td><JobCell job={ws.jobFor(v.id)} /></td>
              <td>{v.customerName} <span className="muted mono small">{v.customerPhone}</span></td>
              {showBranch && <td>{ws.branchName(v.branchId)}</td>}
              <td className="muted">{formatDate(v.createdAt)}</td>
              {(canUpdate || canAssign) && (
                <td className="right row-actions">
                  {canAssign && (
                    <button onClick={() => setAssigning(v)}>
                      {ws.jobFor(v.id) && ws.jobFor(v.id)!.stage !== 'COMPLETED' ? 'Mechanic' : 'Assign'}
                    </button>
                  )}
                  {canUpdate && <button onClick={() => setUpdating(v)}>Status</button>}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
      {updating && <UpdateStatus ws={ws} vehicle={updating} onClose={() => setUpdating(null)} />}
      {assigning && <AssignMechanic ws={ws} vehicle={assigning} onClose={() => setAssigning(null)} />}
    </>
  );
}

/** Who's on the vehicle and where their job is, with the customer's page. */
function JobCell({ job }: { job?: Job }) {
  if (!job) return dash;
  const quote = job.quotes[0];
  return (
    <div>
      <div>{job.mechanicName}</div>
      <div className="small">
        <span className={job.stage === 'CHANGES_REQUESTED' ? 'error-text' : 'muted'}>{JOB_STAGE_LABELS[job.stage]}</span>
        {quote && <span className="muted"> · {formatRupees(quote.total)}</span>}
        {' · '}
        <a href={job.customerLink} target="_blank" rel="noreferrer">Customer page</a>
      </div>
    </div>
  );
}

export function StatusBadge({ status }: { status: VehicleStatus }) {
  return <span className={`status status-${status.toLowerCase().replace(/_/g, '-')}`}>{statusLabel(status)}</span>;
}

// ---- Branch breakdown (owners and super admins) ----

export function BranchBreakdown({ ws, onOpen }: { ws: Workspace; onOpen?: (branchId: string) => void }) {
  const week = startOfWeek();
  const rows = ws.branches
    .filter((b) => ws.scope === null || b.id === ws.scope)
    .map((b) => ({
      branch: b,
      team: ws.members.filter((m) => m.branchIds.includes(b.id) && m.active).length,
      customers: ws.customers.filter((c) => c.branchId === b.id),
      vehicles: ws.vehicles.filter((v) => v.branchId === b.id),
    }));
  if (rows.length === 0) return <EmptyState title="No workshops yet" />;
  return (
    <table>
      <thead>
        <tr><th>Branch</th><th>Team</th><th>Customers</th><th>Vehicles</th><th>New this week</th>{onOpen && <th />}</tr>
      </thead>
      <tbody>
        {rows.map((r) => (
          <tr key={r.branch.id}>
            <td>{r.branch.name}{r.branch.address && <div className="muted small">{r.branch.address}</div>}</td>
            <td>{r.team}</td>
            <td>{r.customers.length}</td>
            <td>{r.vehicles.length}</td>
            <td>{since(r.customers, week).length} customers · {since(r.vehicles, week).length} vehicles</td>
            {onOpen && <td className="right"><button onClick={() => onOpen(r.branch.id)}>View</button></td>}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

// ---- Lookup (front desk, mechanics, staff) ----

/**
 * One search box for a mobile number, name or number plate. Shows matching customers with their
 * vehicles, and matching vehicles with their owners.
 */
export function LookupPanel(props: {
  ws: Workspace;
  mode: 'everything' | 'vehicles';
  placeholder: string;
  onAddVehicle?: (customerId: string) => void;
  action?: ReactNode;
}) {
  const { ws } = props;
  const [query, setQuery] = useState('');
  const active = query.trim().length >= 2;
  const customers = active && props.mode === 'everything' ? ws.customers.filter((c) => matchCustomer(c, query)).slice(0, 8) : [];
  const shown = new Set(customers.map((c) => c.id));
  const vehicles = active ? ws.vehicles.filter((v) => matchVehicle(v, query) && !shown.has(v.customerId)).slice(0, 10) : [];

  return (
    <div className="lookup">
      <div className="lookup-bar">
        <Search value={query} onChange={setQuery} placeholder={props.placeholder} big autoFocus />
        {props.action}
      </div>
      {active && customers.length === 0 && vehicles.length === 0 && (
        <EmptyState title="Nothing found">
          No {props.mode === 'vehicles' ? 'vehicle' : 'customer or vehicle'} matches “{query.trim()}”.
        </EmptyState>
      )}
      {customers.length > 0 && (
        <div className="result-grid">
          {customers.map((c) => {
            const theirs = ws.vehicles.filter((v) => v.customerId === c.id);
            return (
              <div key={c.id} className="result-card">
                <div className="result-head">
                  <div>
                    <strong>{c.name}</strong>
                    <div className="mono small">{c.phone}</div>
                  </div>
                  {props.onAddVehicle && <button onClick={() => props.onAddVehicle!(c.id)}>+ Vehicle</button>}
                </div>
                {theirs.length === 0 ? <p className="muted small">No vehicles yet</p> : (
                  <ul className="plates">
                    {theirs.map((v) => (
                      <li key={v.id}><span className="mono plate">{v.registrationNumber}</span> <span className="muted">{v.make} {v.model}</span></li>
                    ))}
                  </ul>
                )}
              </div>
            );
          })}
        </div>
      )}
      {vehicles.length > 0 && <VehicleRows ws={ws} vehicles={vehicles} showBranch={ws.scope === null && ws.branches.length > 1} />}
    </div>
  );
}

export function formatDate(ms: number): string {
  const date = new Date(ms);
  const today = new Date();
  if (date.toDateString() === today.toDateString()) {
    return `Today ${date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })}`;
  }
  return date.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: date.getFullYear() === today.getFullYear() ? undefined : 'numeric' });
}
