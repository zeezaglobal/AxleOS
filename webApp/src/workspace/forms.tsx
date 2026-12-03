import { FormEvent, ReactNode, useState } from 'react';
import { api, assignableRoles, Branch, Customer, Role, ROLE_DESCRIPTIONS, ROLE_NAMES } from '../api.ts';
import { ErrorText, Field, Modal, SubmitButton } from '../components/ui.tsx';
import { Workspace } from './useWorkspace.ts';

export type FormKind =
  | { kind: 'member' }
  | { kind: 'customer' }
  | { kind: 'vehicle'; customerId?: string }
  | { kind: 'walkin' }
  | { kind: 'workshop' };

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
  }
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
    const problem = !name.trim() ? "Enter the customer's name" : !phone.trim() ? 'Enter a mobile number' : null;
    if (problem) return save.setError(problem);
    void save.run(async () => {
      onSaved(await api.addCustomer({ branchId, name: name.trim(), phone: phone.trim(), email: email.trim() }), thenVehicle);
    });
  }

  return (
    <Modal title="Add a customer" subtitle="The customer signs in to the AxleOS app with this mobile number to see their vehicles." onClose={onClose} busy={save.busy}>
      <form onSubmit={submit} className="form">
        <BranchField branches={ws.branches} value={branchId} onChange={setBranchId} />
        <Field label="Name" value={name} onChange={setName} autoFocus />
        <Field label="Mobile number" type="tel" inputMode="tel" value={phone} onChange={setPhone} hint="10-digit numbers get +91 added" />
        <Field label="Email (optional)" type="email" value={email} onChange={setEmail} />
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
    const problem = !digits ? 'Enter the mobile number' : !existing && !name.trim() ? "Enter the customer's name" : vehicleProblem(values);
    if (problem) return save.setError(problem);
    void save.run(async () => {
      const customer = existing ?? await api.addCustomer({ branchId, name: name.trim(), phone: phone.trim(), email: '' });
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
          <Field label="Customer name" value={name} onChange={setName} hint={digits.length >= 10 ? 'New customer' : undefined} />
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
