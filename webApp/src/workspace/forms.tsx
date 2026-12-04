import { FormEvent, ReactNode, useState } from 'react';
import {
  api, assignableRoles, Branch, Customer, generatePassword, JOB_STAGE_LABELS, Role, ROLE_DESCRIPTIONS, ROLE_NAMES, statusLabel, Vehicle, VEHICLE_STATUSES,
  User, VehicleStatus,
} from '../api.ts';
import { ErrorText, Field, Modal, SubmitButton } from '../components/ui.tsx';
import { Workspace } from './useWorkspace.ts';

export type FormKind =
  | { kind: 'member' }
  | { kind: 'customer' }
  | { kind: 'vehicle'; customerId?: string }
  | { kind: 'walkin' }
  | { kind: 'workshop' }
  | { kind: 'announcement' };

/** Where to go after saving, so the dashboard can show the new record. */
export type SavedTo = 'team' | 'customers' | 'vehicles' | 'workshops';

/** Shows whichever "add" form is open. */
export function FormHost(props: { ws: Workspace; form: FormKind | null; setForm: (f: FormKind | null) => void; onSaved?: (to: SavedTo) => void }) {
  const { ws, form, setForm } = props;
  if (!form) return null;
  const close = () => setForm(null);
  const done = (message: string, to: SavedTo, next: FormKind | null = null) => {
    ws.notify(message);
    setForm(next);
    props.onSaved?.(to);
    void ws.reload();
  };
  switch (form.kind) {
    case 'member':
      return <AddMember ws={ws} onClose={close} onSaved={(m) => done(`Added ${m.name} as ${ROLE_NAMES[m.role]}`, 'team')} />;
    case 'customer':
      return (
        <AddCustomer ws={ws} onClose={close} onSaved={(c, thenVehicle) => thenVehicle
          ? done(`Added ${c.name}. Now add their vehicle.`, 'customers', { kind: 'vehicle', customerId: c.id })
          : done(`Added ${c.name}`, 'customers')} />
      );
    case 'vehicle':
      return (
        <AddVehicle ws={ws} preselected={form.customerId} onClose={close}
          onNeedCustomer={() => setForm({ kind: 'customer' })}
          onSaved={(plate, owner) => done(`Added ${plate} for ${owner}`, 'vehicles')} />
      );
    case 'walkin':
      return <WalkIn ws={ws} onClose={close} onSaved={(plate, owner) => done(`Checked in ${plate} for ${owner}`, 'vehicles')} />;
    case 'workshop':
      return <AddWorkshop ws={ws} onClose={close} onSaved={(b) => done(`Added workshop ${b.name}`, 'workshops')} />;
    case 'announcement':
      return <SendAnnouncement ws={ws} onClose={close} onSent={(message) => { ws.notify(message); close(); }} />;
  }
}

// ---- Vehicle status and announcements (pushed to the customer app) ----

/** Moves a vehicle along; the server pushes the change to the owner's phone. */
export function UpdateStatus({ ws, vehicle, onClose }: { ws: Workspace; vehicle: Vehicle; onClose: () => void }) {
  const [status, setStatus] = useState<VehicleStatus>(nextStatus(vehicle.status));
  const [note, setNote] = useState('');
  const save = useSave(ws.handle);
  const option = VEHICLE_STATUSES.find((s) => s.id === status)!;

  function submit(e: FormEvent) {
    e.preventDefault();
    void save.run(async () => {
      await api.updateVehicleStatus(vehicle.id, status, note.trim());
      ws.notify(`${vehicle.registrationNumber} is now "${option.label}". ${vehicle.customerName} has been notified.`);
      onClose();
      void ws.reload();
    });
  }

  return (
    <Modal title={`Update ${vehicle.registrationNumber}`} subtitle={`${vehicle.make} ${vehicle.model} · ${vehicle.customerName} · now ${statusLabel(vehicle.status)}`}
      onClose={onClose} busy={save.busy}>
      <form className="form" onSubmit={submit}>
        <fieldset className="roles">
          <legend>New status</legend>
          {VEHICLE_STATUSES.map((s) => (
            <label key={s.id} className={'role' + (status === s.id ? ' selected' : '')}>
              <input type="radio" name="status" checked={status === s.id} onChange={() => setStatus(s.id)} />
              <span><strong>{s.label}</strong>{s.id === vehicle.status && <span className="muted small"> (current)</span>}</span>
            </label>
          ))}
        </fieldset>
        <Field label="Note for the customer (optional)" value={note} onChange={(v) => setNote(v.slice(0, 300))}
          hint="e.g. Brake pads replaced. Pay at the counter." />
        <p className="muted small">The customer gets: “{option.customerMessage}{note.trim() ? ` Note: ${note.trim()}` : ''}”</p>
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Update and notify" />
      </form>
    </Modal>
  );
}

/** Puts a mechanic on the vehicle. They get a push and record an introduction for the customer. */
export function AssignMechanic({ ws, vehicle, onClose }: { ws: Workspace; vehicle: Vehicle; onClose: () => void }) {
  const job = ws.jobFor(vehicle.id);
  const open = job && job.stage !== 'COMPLETED' ? job : undefined;
  const choices = ws.mechanics.filter((m) => m.branchIds.includes(vehicle.branchId));
  const [mechanicId, setMechanicId] = useState(open?.mechanicId ?? choices[0]?.id ?? '');
  const save = useSave(ws.handle);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!mechanicId) {
      save.setError('Pick a mechanic');
      return;
    }
    void save.run(async () => {
      const result = await api.assignMechanic(vehicle.id, mechanicId);
      ws.notify(`${result.mechanicName} is on ${vehicle.registrationNumber}. They'll send ${vehicle.customerName} an introduction video.`);
      onClose();
      void ws.reload();
    });
  }

  return (
    <Modal title={`${open ? 'Change mechanic for' : 'Assign a mechanic to'} ${vehicle.registrationNumber}`}
      subtitle={open ? `${open.mechanicName} has it now (${JOB_STAGE_LABELS[open.stage]}).` : `${vehicle.make} ${vehicle.model} · ${vehicle.customerName}`}
      onClose={onClose} busy={save.busy}>
      <form className="form" onSubmit={submit}>
        {choices.length === 0 ? (
          <p className="muted">There are no mechanics in {ws.branchName(vehicle.branchId)} yet. Add one from the Team tab.</p>
        ) : (
          <fieldset className="roles">
            <legend>Mechanic</legend>
            {choices.map((m) => (
              <label key={m.id} className={'role' + (mechanicId === m.id ? ' selected' : '')}>
                <input type="radio" name="mechanic" checked={mechanicId === m.id} onChange={() => setMechanicId(m.id)} />
                <span><strong>{m.name}</strong>{open?.mechanicId === m.id && <span className="muted small"> (on it now)</span>}</span>
              </label>
            ))}
          </fieldset>
        )}
        <p className="muted small">The mechanic records a video introducing themself in the AxleOS Mechanic app; the customer gets a link to it.</p>
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label={open ? 'Change mechanic' : 'Assign'} />
      </form>
    </Modal>
  );
}

/** The step after [current], as the likeliest choice. */
function nextStatus(current: VehicleStatus): VehicleStatus {
  const i = VEHICLE_STATUSES.findIndex((s) => s.id === current);
  return VEHICLE_STATUSES[Math.min(i + 1, VEHICLE_STATUSES.length - 1)].id;
}

function SendAnnouncement({ ws, onClose, onSent }: { ws: Workspace; onClose: () => void; onSent: (message: string) => void }) {
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [branchId, setBranchId] = useState<string>(ws.scope ?? '');
  const save = useSave(ws.handle);
  const audience = branchId ? ws.branchName(branchId) : ws.branches.length > 1 ? 'all your branches' : ws.branches[0]?.name ?? '';

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!title.trim() || !body.trim()) {
      save.setError('Enter a title and a message');
      return;
    }
    void save.run(async () => {
      const result = await api.announce({ title: title.trim(), body: body.trim(), branchId: branchId || null });
      onSent(result.customers === 0
        ? 'No customers to send to yet.'
        : `Sent to ${result.customers} customer${result.customers === 1 ? '' : 's'} (${result.devices} phone${result.devices === 1 ? '' : 's'} with the app).`);
    });
  }

  return (
    <Modal title="Send an announcement" subtitle={`A push notification to every customer of ${audience}. It also stays in their app's inbox.`}
      onClose={onClose} busy={save.busy}>
      <form className="form" onSubmit={submit}>
        {ws.branches.length > 1 && (
          <label className="field">
            <span className="field-label">Send to</span>
            <select value={branchId} onChange={(e) => setBranchId(e.target.value)}>
              <option value="">Customers of all branches</option>
              {ws.branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
          </label>
        )}
        <Field label="Title" value={title} onChange={(v) => setTitle(v.slice(0, 80))} autoFocus hint="e.g. Monsoon check-up offer" />
        <label className="field">
          <span className="field-label">Message</span>
          <textarea value={body} rows={4} maxLength={500} onChange={(e) => setBody(e.target.value)} />
          <span className="field-hint">{body.length}/500</span>
        </label>
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Send to customers" />
      </form>
    </Modal>
  );
}

/**
 * Sets a new password for a team member. Passwords are stored only as hashes, so nobody can see
 * the old one; the new one is shown once here to hand over, and they should change it after signing in.
 */
export function ResetPassword({ ws, member, onClose }: { ws: Workspace; member: User; onClose: () => void }) {
  return (
    <SetPasswordModal ws={ws} name={member.name} onClose={onClose}
      title={`Reset password for ${member.name}`}
      subtitle={`${member.email} · ${ROLE_NAMES[member.role]}. Their current password stops working and they're signed out everywhere.`}
      submitLabel="Reset password"
      signInHint={`They sign in with ${member.email} and this password, then change it from their account.`}
      save={(password) => api.resetPassword(member.id, password)}
      notice={`Reset the password for ${member.name}`} />
  );
}

/**
 * Sets the password a customer signs in to the AxleOS app with, using the email on their record.
 * Creates their app account if they don't have one yet.
 */
export function SetCustomerPassword({ ws, customer, onClose }: { ws: Workspace; customer: Customer; onClose: () => void }) {
  return (
    <SetPasswordModal ws={ws} name={customer.name} onClose={onClose}
      title={`App password for ${customer.name}`}
      subtitle={`${customer.email}. Any password they had stops working and they're signed out of the app everywhere.`}
      submitLabel="Set password"
      signInHint={`They sign in to the AxleOS app with ${customer.email} and this password. They can change it with "Forgot password?".`}
      save={(password) => api.setCustomerPassword(customer.id, password)}
      notice={`Set the app password for ${customer.name}`} />
  );
}

function SetPasswordModal(props: {
  ws: Workspace;
  name: string;
  title: string;
  subtitle: string;
  submitLabel: string;
  signInHint: string;
  notice: string;
  save: (password: string) => Promise<void>;
  onClose: () => void;
}) {
  const { onClose } = props;
  const [password, setPassword] = useState(() => generatePassword());
  const [done, setDone] = useState(false);
  const [copied, setCopied] = useState(false);
  const save = useSave(props.ws.handle);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (password.length < 8) return save.setError('Password must be at least 8 characters');
    void save.run(async () => {
      await props.save(password);
      setDone(true);
      props.ws.notify(props.notice);
    });
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(password);
      setCopied(true);
    } catch {
      save.setError("Couldn't copy. Select the password and copy it yourself.");
    }
  }

  if (done) {
    return (
      <Modal title={`New password for ${props.name}`} subtitle="Give it to them now: it won't be shown again. They've been signed out on every device." onClose={onClose}>
        <div className="secret">
          <code>{password}</code>
          <button type="button" onClick={copy}>{copied ? 'Copied' : 'Copy'}</button>
        </div>
        <p className="muted small">{props.signInHint}</p>
        <ErrorText error={save.error} />
        <div className="form-actions"><button className="primary" onClick={onClose}>Done</button></div>
      </Modal>
    );
  }

  return (
    <Modal title={props.title} subtitle={props.subtitle} onClose={onClose} busy={save.busy}>
      <form className="form" onSubmit={submit}>
        <label className="field">
          <span className="field-label">New password</span>
          <div className="secret-input">
            <input type="text" value={password} onChange={(e) => { setPassword(e.target.value); setCopied(false); }}
              autoComplete="off" spellCheck={false} autoFocus style={{ fontFamily: 'var(--mono)' }} />
            <button type="button" onClick={() => { setPassword(generatePassword()); setCopied(false); }}>Generate</button>
          </div>
          <span className="field-hint">At least 8 characters. A random one is filled in; you can type your own.</span>
        </label>
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label={props.submitLabel} />
      </form>
    </Modal>
  );
}

// ---- Helpers ----

function useSave(onError: (e: unknown) => string) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  /** Runs [action]; on failure shows the message and keeps the form open. */
  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (e) {
      setError(onError(e));
      setBusy(false);
    }
  }
  return { busy, error, setError, run };
}

function Actions({ busy, onClose, label }: { busy: boolean; onClose: () => void; label: string }) {
  return (
    <div className="form-actions">
      <button type="button" onClick={onClose} disabled={busy}>Cancel</button>
      <SubmitButton busy={busy}>{label}</SubmitButton>
    </div>
  );
}

/** Branch picker, shown only when the user can add to more than one branch. */
function BranchField({ branches, value, onChange, label = 'Branch' }: { branches: Branch[]; value: string; onChange: (id: string) => void; label?: string }) {
  if (branches.length <= 1) return null;
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <select value={value} onChange={(e) => onChange(e.target.value)}>
        {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
      </select>
    </label>
  );
}

const defaultBranch = (ws: Workspace) => ws.scope ?? ws.branches[0]?.id ?? '';

function VehicleFields(props: { values: VehicleValues; set: (v: VehicleValues) => void; autoFocus?: boolean }) {
  const { values, set } = props;
  return (
    <>
      <Field label="Registration number" value={values.registration} onChange={(v) => set({ ...values, registration: v.toUpperCase() })}
        autoFocus={props.autoFocus} hint="Spaces and dashes are removed, e.g. KL07AB1234" style={{ fontFamily: 'var(--mono)' }} />
      <div className="row">
        <Field label="Make" value={values.make} onChange={(v) => set({ ...values, make: v })} hint="e.g. Maruti" />
        <Field label="Model" value={values.model} onChange={(v) => set({ ...values, model: v })} hint="e.g. Swift" />
      </div>
      <div className="row">
        <Field label="Year (optional)" value={values.year} inputMode="numeric" onChange={(v) => set({ ...values, year: v.replace(/\D/g, '').slice(0, 4) })} />
        <Field label="Color (optional)" value={values.color} onChange={(v) => set({ ...values, color: v })} />
      </div>
    </>
  );
}

interface VehicleValues { registration: string; make: string; model: string; year: string; color: string }
const EMPTY_VEHICLE: VehicleValues = { registration: '', make: '', model: '', year: '', color: '' };

function vehicleProblem(v: VehicleValues): string | null {
  return !v.registration.trim() ? 'Enter the registration number'
    : !v.make.trim() ? 'Enter the make'
    : !v.model.trim() ? 'Enter the model'
    : null;
}

function vehicleRequest(customerId: string, v: VehicleValues) {
  return {
    customerId,
    registrationNumber: v.registration,
    make: v.make.trim(),
    model: v.model.trim(),
    year: v.year ? Number(v.year) : null,
    color: v.color.trim(),
  };
}

// ---- Forms ----

function AddMember({ ws, onClose, onSaved }: { ws: Workspace; onClose: () => void; onSaved: (m: { name: string; role: Role }) => void }) {
  const roles = assignableRoles(ws.user.role);
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [role, setRole] = useState<Role | null>(null);
  const [branchId, setBranchId] = useState(defaultBranch(ws));
  const save = useSave(ws.handle);

  function submit(e: FormEvent) {
    e.preventDefault();
    const problem = !name.trim() ? 'Enter their name'
      : !email.trim() ? 'Enter their email'
      : password.length < 8 ? 'Password must be at least 8 characters'
      : !role ? 'Choose a role'
      : !branchId ? 'Choose a branch'
      : null;
    if (problem || !role) return save.setError(problem);
    void save.run(async () => {
      onSaved(await api.addMember({ name: name.trim(), email: email.trim(), password, role, branchIds: [branchId] }));
    });
  }

  return (
    <Modal title="Add a team member" subtitle="They sign in to this portal with this email and password. Share it with them." onClose={onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <Field label="Name" value={name} onChange={setName} autoFocus />
        <Field label="Email" type="email" value={email} onChange={setEmail} autoComplete="off" />
        <Field label="Temporary password" type="password" value={password} onChange={setPassword} hint="At least 8 characters" autoComplete="new-password" />
        <BranchField branches={ws.branches} value={branchId} onChange={setBranchId} />
        <fieldset className="roles">
          <legend>Role</legend>
          {roles.map((r) => (
            <label key={r} className={role === r ? 'role selected' : 'role'}>
              <input type="radio" name="role" checked={role === r} onChange={() => setRole(r)} />
              <span><strong>{ROLE_NAMES[r]}</strong><br /><span className="muted small">{ROLE_DESCRIPTIONS[r]}</span></span>
            </label>
          ))}
        </fieldset>
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Add member" />
      </form>
    </Modal>
  );
}

function AddCustomer({ ws, onClose, onSaved }: { ws: Workspace; onClose: () => void; onSaved: (c: Customer, thenVehicle: boolean) => void }) {
  const canAddVehicle = ws.can('VEHICLE_CREATE');
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [branchId, setBranchId] = useState(defaultBranch(ws));
  const [thenVehicle, setThenVehicle] = useState(canAddVehicle);
  const save = useSave(ws.handle);

  function submit(e: FormEvent) {
    e.preventDefault();
    const problem = !name.trim() ? "Enter the customer's name" : !phone.trim() ? 'Enter a mobile number' : emailProblem(email);
    if (problem) return save.setError(problem);
    void save.run(async () => {
      onSaved(await api.addCustomer({ branchId, name: name.trim(), phone: phone.trim(), email: email.trim() }), thenVehicle);
    });
  }

  return (
    <Modal title="Add a customer" subtitle="The customer signs in to the AxleOS app with this mobile number or email to see their vehicles." onClose={onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <BranchField branches={ws.branches} value={branchId} onChange={setBranchId} />
        <Field label="Name" value={name} onChange={setName} autoFocus />
        <Field label="Mobile number" type="tel" inputMode="tel" value={phone} onChange={setPhone} hint="10-digit numbers get +91 added" />
        <Field label="Email (optional)" type="email" value={email} onChange={setEmail} hint="Quote codes and updates go here instead of by text" />
        {canAddVehicle && (
          <label className="check">
            <input type="checkbox" checked={thenVehicle} onChange={(e) => setThenVehicle(e.target.checked)} />
            Add their vehicle next
          </label>
        )}
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Save customer" />
      </form>
    </Modal>
  );
}

/** Optional: with it they can sign in to the app by email and get quote codes there instead of by text. */
function emailProblem(email: string): string | null {
  const value = email.trim();
  if (!value) return null;
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value) ? null : 'Enter a valid email';
}

/** Fix a customer's name, number or email, e.g. add the email so they can use the app. */
export function EditCustomer({ ws, customer, onClose }: { ws: Workspace; customer: Customer; onClose: () => void }) {
  const [name, setName] = useState(customer.name);
  const [phone, setPhone] = useState(customer.phone);
  const [email, setEmail] = useState(customer.email);
  const save = useSave(ws.handle);

  function submit(e: FormEvent) {
    e.preventDefault();
    const problem = !name.trim() ? "Enter the customer's name" : !phone.trim() ? 'Enter a mobile number' : emailProblem(email);
    if (problem) return save.setError(problem);
    void save.run(async () => {
      const saved = await api.updateCustomer(customer.id, { name: name.trim(), phone: phone.trim(), email: email.trim() });
      ws.notify(`Saved ${saved.name}`);
      onClose();
      void ws.reload();
    });
  }

  return (
    <Modal title={`Edit ${customer.name}`} subtitle="They see every vehicle recorded under this number or email when they sign in to the AxleOS app." onClose={onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <Field label="Name" value={name} onChange={setName} />
        <Field label="Mobile number" type="tel" inputMode="tel" value={phone} onChange={setPhone} hint="10-digit numbers get +91 added" />
        <Field label="Email (optional)" type="email" value={email} onChange={setEmail} />
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Save" />
      </form>
    </Modal>
  );
}

function AddVehicle(props: {
  ws: Workspace;
  preselected?: string;
  onClose: () => void;
  onNeedCustomer: () => void;
  onSaved: (plate: string, owner: string) => void;
}) {
  const { ws } = props;
  const [customerId, setCustomerId] = useState(props.preselected ?? '');
  const [values, setValues] = useState(EMPTY_VEHICLE);
  const save = useSave(ws.handle);

  if (ws.customers.length === 0 && !props.preselected) {
    return (
      <Modal title="Add a vehicle" onClose={props.onClose}>
        <p>There are no customers yet. Add the owner first.</p>
        <div className="form-actions">
          <button onClick={props.onClose}>Cancel</button>
          {ws.can('CUSTOMER_CREATE') && <button className="primary" onClick={props.onNeedCustomer}>Add a customer</button>}
        </div>
      </Modal>
    );
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    const problem = !customerId ? "Choose the vehicle's owner" : vehicleProblem(values);
    if (problem) return save.setError(problem);
    void save.run(async () => {
      const vehicle = await api.addVehicle(vehicleRequest(customerId, values));
      props.onSaved(vehicle.registrationNumber, vehicle.customerName);
    });
  }

  return (
    <Modal title="Add a vehicle" subtitle="Every vehicle belongs to a customer." onClose={props.onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <label className="field">
          <span className="field-label">Owner</span>
          <select value={customerId} onChange={(e) => setCustomerId(e.target.value)} autoFocus={!props.preselected}>
            <option value="">Choose a customer…</option>
            {ws.customers.map((c) => <option key={c.id} value={c.id}>{c.name} · {c.phone}</option>)}
          </select>
        </label>
        <VehicleFields values={values} set={setValues} autoFocus={!!props.preselected} />
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={props.onClose} label="Add vehicle" />
      </form>
    </Modal>
  );
}

/**
 * Front desk check-in in one step. Type the mobile number first: a returning customer is found
 * automatically, otherwise their name is asked for and they are added with the vehicle.
 */
function WalkIn({ ws, onClose, onSaved }: { ws: Workspace; onClose: () => void; onSaved: (plate: string, owner: string) => void }) {
  const [phone, setPhone] = useState('');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [branchId, setBranchId] = useState(defaultBranch(ws));
  const [values, setValues] = useState(EMPTY_VEHICLE);
  const save = useSave(ws.handle);

  const digits = phone.replace(/\D/g, '');
  // Stored numbers carry a country code, so match on the last 10 digits.
  const existing = digits.length >= 10
    ? ws.customers.find((c) => c.branchId === branchId && c.phone.replace(/\D/g, '').endsWith(digits.slice(-10)))
    : undefined;

  function submit(e: FormEvent) {
    e.preventDefault();
    const problem = !digits ? 'Enter the mobile number'
      : !existing && !name.trim() ? "Enter the customer's name"
      : !existing ? emailProblem(email) ?? vehicleProblem(values)
      : vehicleProblem(values);
    if (problem) return save.setError(problem);
    void save.run(async () => {
      const customer = existing ?? await api.addCustomer({ branchId, name: name.trim(), phone: phone.trim(), email: email.trim() });
      try {
        const vehicle = await api.addVehicle(vehicleRequest(customer.id, values));
        onSaved(vehicle.registrationNumber, vehicle.customerName);
      } catch (err) {
        // The customer was saved; only the vehicle needs fixing.
        if (!existing) ws.notify(`Added ${customer.name}, but the vehicle wasn't saved.`);
        throw err;
      }
    });
  }

  return (
    <Modal title="New walk-in" subtitle="Check in a customer and their vehicle." onClose={onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <BranchField branches={ws.branches} value={branchId} onChange={setBranchId} />
        <Field label="Mobile number" type="tel" inputMode="tel" value={phone} onChange={setPhone} autoFocus />
        {existing ? (
          <div className="found">Returning customer: <strong>{existing.name}</strong> · {existing.vehicleCount} vehicle(s) on record</div>
        ) : (
          <>
            <Field label="Customer name" value={name} onChange={setName} hint={digits.length >= 10 ? 'New customer' : undefined} />
            <Field label="Email (optional)" type="email" value={email} onChange={setEmail} hint="Quote codes and updates go here instead of by text" />
          </>
        )}
        <VehicleFields values={values} set={setValues} />
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Check in" />
      </form>
    </Modal>
  );
}

/** Super admin: a new workshop (branch), optionally with its owner's account. */
function AddWorkshop({ ws, onClose, onSaved }: { ws: Workspace; onClose: () => void; onSaved: (b: Branch) => void }) {
  const [name, setName] = useState('');
  const [address, setAddress] = useState('');
  const [ownerName, setOwnerName] = useState('');
  const [ownerEmail, setOwnerEmail] = useState('');
  const [ownerPassword, setOwnerPassword] = useState('');
  const save = useSave(ws.handle);
  const withOwner = ownerName.trim() !== '' || ownerEmail.trim() !== '' || ownerPassword !== '';

  function submit(e: FormEvent) {
    e.preventDefault();
    const problem = !name.trim() ? 'Enter the workshop name'
      : withOwner && !ownerName.trim() ? "Enter the owner's name"
      : withOwner && !ownerEmail.trim() ? "Enter the owner's email"
      : withOwner && ownerPassword.length < 8 ? "The owner's password must be at least 8 characters"
      : null;
    if (problem) return save.setError(problem);
    void save.run(async () => {
      const branch = await api.addBranch({ name: name.trim(), address: address.trim() });
      if (withOwner) {
        try {
          await api.addMember({ name: ownerName.trim(), email: ownerEmail.trim(), password: ownerPassword, role: 'BRANCH_OWNER', branchIds: [branch.id] });
        } catch (err) {
          ws.notify(`Added workshop ${branch.name}, but not its owner.`);
          throw err;
        }
      }
      onSaved(branch);
    });
  }

  return (
    <Modal title="Add a workshop" subtitle="Creates a branch. Add its owner now or later from Users." onClose={onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <Field label="Workshop name" value={name} onChange={setName} autoFocus />
        <Field label="Address (optional)" value={address} onChange={setAddress} />
        <Group title="Owner (optional)">
          <Field label="Owner's name" value={ownerName} onChange={setOwnerName} />
          <Field label="Owner's email" type="email" value={ownerEmail} onChange={setOwnerEmail} autoComplete="off" />
          <Field label="Temporary password" type="password" value={ownerPassword} onChange={setOwnerPassword} hint="At least 8 characters" autoComplete="new-password" />
        </Group>
        <ErrorText error={save.error} />
        <Actions busy={save.busy} onClose={onClose} label="Add workshop" />
      </form>
    </Modal>
  );
}

function Group({ title, children }: { title: string; children: ReactNode }) {
  return (
    <fieldset className="group">
      <legend>{title}</legend>
      {children}
    </fieldset>
  );
}
