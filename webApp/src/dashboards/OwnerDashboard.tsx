import { useState } from 'react';
import { AppointmentsTable, useAppointments } from '../workspace/appointments.tsx';
import { FormHost, FormKind } from '../workspace/forms.tsx';
import { BusinessInsights } from '../workspace/insights.tsx';
import { Shell } from '../workspace/Shell.tsx';
import { since, startOfWeek, useWorkspace } from '../workspace/useWorkspace.ts';
import {
  BranchBreakdown, CustomersTable, RoleSummary, SectionHeader, StatCard, Stats, TeamTable, VehiclesTable,
} from '../workspace/widgets.tsx';
import { DashboardProps, firstName, QuickActions } from './common.tsx';

type Section = 'overview' | 'team' | 'customers' | 'vehicles' | 'appointments';

/** The business at a glance: growth across all the owner's branches, and each branch's numbers. */
export function OwnerDashboard({ user, onLogout, onSessionExpired }: DashboardProps) {
  const ws = useWorkspace(user, onSessionExpired, { allBranches: true });
  const [section, setSection] = useState<Section>('overview');
  const [form, setForm] = useState<FormKind | null>(null);
  const appointments = useAppointments(ws);
  const week = startOfWeek();
  const showBranch = ws.scope === null && ws.branches.length > 1;
  const newCustomers = since(ws.customers, week);
  const newVehicles = since(ws.vehicles, week);
  const returning = newVehicles.filter((v) => !newCustomers.some((c) => c.id === v.customerId)).length;
  const scopeLabel = ws.scope ? ws.branchName(ws.scope) : ws.branches.length > 1 ? `All ${ws.branches.length} branches` : ws.branches[0]?.name ?? '';

  const add = {
    member: ws.can('USER_CREATE') && <button key="m" onClick={() => setForm({ kind: 'member' })}>+ Add team member</button>,
    customer: ws.can('CUSTOMER_CREATE') && <button key="c" onClick={() => setForm({ kind: 'customer' })}>+ Add customer</button>,
    vehicle: ws.can('VEHICLE_CREATE') && <button key="v" onClick={() => setForm({ kind: 'vehicle' })}>+ Add vehicle</button>,
    announce: ws.can('NOTIFICATION_SEND') && <button key="a" onClick={() => setForm({ kind: 'announcement' })}>Send announcement</button>,
  };

  return (
    <Shell ws={ws} title="Owner dashboard" active={section} onSelect={setSection} onLogout={onLogout}
      sections={[
        { id: 'overview', label: 'Business' },
        { id: 'appointments', label: 'Appointments', count: appointments.waiting },
        { id: 'team', label: 'Team', count: ws.members.length },
        { id: 'customers', label: 'Customers', count: ws.customers.length },
        { id: 'vehicles', label: 'Vehicles', count: ws.vehicles.length },
      ]}>
      {section === 'overview' && (
        <>
          <SectionHeader title={`Hello, ${firstName(user)}`} subtitle={scopeLabel} />
          <Stats>
            <StatCard label="Customers" value={ws.customers.length} hint={`+${newCustomers.length} in the last 7 days`} onClick={() => setSection('customers')} />
            <StatCard label="Vehicles" value={ws.vehicles.length} hint={`+${newVehicles.length} in the last 7 days`} onClick={() => setSection('vehicles')} />
            <StatCard label="Returning customers" value={returning} hint="New vehicles from existing customers this week" />
            <StatCard label="Team" value={ws.members.filter((m) => m.active).length} onClick={() => setSection('team')} />
          </Stats>
          <QuickActions>{[add.member, add.customer, add.vehicle, add.announce]}</QuickActions>
          <BusinessInsights ws={ws} />
          <h2>{ws.branches.length > 1 ? 'Branches' : 'Your branch'}</h2>
          <BranchBreakdown ws={ws} onOpen={ws.branches.length > 1 ? (id) => ws.setScope(id) : undefined} />
          <h2>Team</h2>
          <RoleSummary members={ws.members} />
          {ws.vehicles.length > 0 && (
            <>
              <h2>Latest vehicles</h2>
              <VehiclesTable ws={ws} showBranch={showBranch} limit={5} />
            </>
          )}
        </>
      )}
      {section === 'team' && (
        <>
          <SectionHeader title="Team" subtitle={scopeLabel} action={add.member && <button className="primary" onClick={() => setForm({ kind: 'member' })}>+ Add member</button>} />
          <TeamTable ws={ws} members={ws.members} showBranch={showBranch} filterable />
        </>
      )}
      {section === 'customers' && (
        <>
          <SectionHeader title="Customers" subtitle={scopeLabel} action={add.customer && <button className="primary" onClick={() => setForm({ kind: 'customer' })}>+ Add customer</button>} />
          <CustomersTable ws={ws} showBranch={showBranch} searchable
            onAddVehicle={ws.can('VEHICLE_CREATE') ? (id) => setForm({ kind: 'vehicle', customerId: id }) : undefined} />
        </>
      )}
      {section === 'vehicles' && (
        <>
          <SectionHeader title="Vehicles" subtitle={scopeLabel} action={add.vehicle && <button className="primary" onClick={() => setForm({ kind: 'vehicle' })}>+ Add vehicle</button>} />
          <VehiclesTable ws={ws} showBranch={showBranch} searchable />
        </>
      )}
      {section === 'appointments' && (
        <>
          <SectionHeader title="Appointments" subtitle="Service bookings from the customer app. Confirm or decline: the customer is notified." />
          <AppointmentsTable ws={ws} data={appointments} showBranch={showBranch} />
        </>
      )}
      <FormHost ws={ws} form={form} setForm={setForm} onSaved={(to) => to !== 'workshops' && setSection(to)} />
    </Shell>
  );
}
