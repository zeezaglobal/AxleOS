import { useState } from 'react';
import { FormHost, FormKind } from '../workspace/forms.tsx';
import { Shell } from '../workspace/Shell.tsx';
import { since, startOfWeek, useWorkspace } from '../workspace/useWorkspace.ts';
import { BranchBreakdown, CustomersTable, SectionHeader, StatCard, Stats, TeamTable, VehiclesTable } from '../workspace/widgets.tsx';
import { DashboardProps } from './common.tsx';

type Section = 'overview' | 'workshops' | 'users' | 'customers' | 'vehicles';

/** Platform view: every workshop on AxleOS, their owners and their numbers. */
export function SuperAdminDashboard({ user, onLogout, onSessionExpired }: DashboardProps) {
  const ws = useWorkspace(user, onSessionExpired, { allBranches: true });
  const [section, setSection] = useState<Section>('overview');
  const [form, setForm] = useState<FormKind | null>(null);
  const week = startOfWeek();
  const owners = ws.members.filter((m) => m.role === 'BRANCH_OWNER');
  const addWorkshop = (
    <>
      {ws.can('NOTIFICATION_SEND') && <button onClick={() => setForm({ kind: 'announcement' })}>Send announcement</button>}
      <button className="primary" onClick={() => setForm({ kind: 'workshop' })}>+ Add workshop</button>
    </>
  );
  const all = ws.scope === null;

  return (
    <Shell ws={ws} title="Platform admin" active={section} onSelect={setSection} onLogout={onLogout}
      sections={[
        { id: 'overview', label: 'Overview' },
        { id: 'workshops', label: 'Workshops', count: ws.branches.length },
        { id: 'users', label: 'Users', count: ws.members.length },
        { id: 'customers', label: 'Customers', count: ws.customers.length },
        { id: 'vehicles', label: 'Vehicles', count: ws.vehicles.length },
      ]}>
      {section === 'overview' && (
        <>
          <SectionHeader title="AxleOS platform" subtitle={all ? 'All workshops' : ws.branchName(ws.scope!)} action={addWorkshop} />
          <Stats>
            <StatCard label="Workshops" value={ws.branches.length} onClick={() => setSection('workshops')} />
            <StatCard label="Owners" value={owners.length} hint={`${ws.members.length} users in total`} onClick={() => setSection('users')} />
            <StatCard label="Customers" value={ws.customers.length} hint={`+${since(ws.customers, week).length} this week`} onClick={() => setSection('customers')} />
            <StatCard label="Vehicles" value={ws.vehicles.length} hint={`+${since(ws.vehicles, week).length} this week`} onClick={() => setSection('vehicles')} />
          </Stats>
          <h2>Workshops</h2>
          <BranchBreakdown ws={ws} onOpen={(id) => ws.setScope(id)} />
        </>
      )}
      {section === 'workshops' && (
        <>
          <SectionHeader title="Workshops" subtitle="Each workshop is a branch with its own owner and team." action={addWorkshop} />
          <BranchBreakdown ws={ws} onOpen={(id) => { ws.setScope(id); setSection('overview'); }} />
        </>
      )}
      {section === 'users' && (
        <>
          <SectionHeader title="Users" subtitle="Everyone who signs in to this portal."
            action={ws.branches.length > 0 && <button className="primary" onClick={() => setForm({ kind: 'member' })}>+ Add user</button>} />
          <TeamTable ws={ws} members={ws.members} showBranch filterable />
        </>
      )}
      {section === 'customers' && (
        <>
          <SectionHeader title="Customers" />
          <CustomersTable ws={ws} showBranch={all} searchable />
        </>
      )}
      {section === 'vehicles' && (
        <>
          <SectionHeader title="Vehicles" />
          <VehiclesTable ws={ws} showBranch={all} searchable />
        </>
      )}
      <FormHost ws={ws} form={form} setForm={setForm} onSaved={(to) => setSection(to === 'team' ? 'users' : to)} />
    </Shell>
  );
}
