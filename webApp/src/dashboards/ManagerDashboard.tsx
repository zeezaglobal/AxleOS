import { useState } from 'react';
import { AppointmentsTable, useAppointments } from '../workspace/appointments.tsx';
import { FormHost, FormKind } from '../workspace/forms.tsx';
import { Shell } from '../workspace/Shell.tsx';
import { since, startOfToday, startOfWeek, useWorkspace } from '../workspace/useWorkspace.ts';
import {
  CustomersTable, RoleSummary, SectionHeader, StatCard, Stats, TeamTable, VehiclesTable,
} from '../workspace/widgets.tsx';
import { DashboardProps, firstName, QuickActions } from './common.tsx';

type Section = 'today' | 'team' | 'customers' | 'vehicles' | 'appointments';

/** Running one branch day to day: today's work, this week, and who's on the team. */
export function ManagerDashboard({ user, onLogout, onSessionExpired }: DashboardProps) {
  const ws = useWorkspace(user, onSessionExpired, { allBranches: false });
  const [section, setSection] = useState<Section>('today');
  const [form, setForm] = useState<FormKind | null>(null);
  const appointments = useAppointments(ws);
  const today = startOfToday();
  const week = startOfWeek();
  const vehiclesToday = since(ws.vehicles, today);
  const branch = ws.scope ? ws.branchName(ws.scope) : '';

  return (
    <Shell ws={ws} title="Branch manager" active={section} onSelect={setSection} onLogout={onLogout}
      sections={[
        { id: 'today', label: 'Today' },
        { id: 'appointments', label: 'Appointments', count: appointments.waiting },
        { id: 'team', label: 'Team', count: ws.members.length },
        { id: 'customers', label: 'Customers', count: ws.customers.length },
        { id: 'vehicles', label: 'Vehicles', count: ws.vehicles.length },
      ]}>
      {section === 'today' && (
        <>
          <SectionHeader title={`Good day, ${firstName(user)}`} subtitle={`Today at ${branch}`} />
          <Stats>
            <StatCard label="Vehicles in today" value={vehiclesToday.length} onClick={() => setSection('vehicles')} />
            <StatCard label="New customers today" value={since(ws.customers, today).length} onClick={() => setSection('customers')} />
            <StatCard label="Vehicles this week" value={since(ws.vehicles, week).length} hint={`${ws.vehicles.length} on record`} />
            <StatCard label="Team on roster" value={ws.members.filter((m) => m.active).length} onClick={() => setSection('team')} />
          </Stats>
          <QuickActions>{[
            ws.can('VEHICLE_CREATE') && <button key="w" className="primary" onClick={() => setForm({ kind: 'walkin' })}>+ New walk-in</button>,
            ws.can('USER_CREATE') && <button key="m" onClick={() => setForm({ kind: 'member' })}>+ Add team member</button>,
            ws.can('CUSTOMER_CREATE') && <button key="c" onClick={() => setForm({ kind: 'customer' })}>+ Add customer</button>,
            ws.can('NOTIFICATION_SEND') && <button key="a" onClick={() => setForm({ kind: 'announcement' })}>Send announcement</button>,
          ]}</QuickActions>
          <h2>Team</h2>
          <RoleSummary members={ws.members} />
          <h2>Vehicles in today</h2>
          <VehiclesTable ws={ws} vehicles={vehiclesToday} showBranch={false} empty="No vehicles checked in yet today" />
        </>
      )}
      {section === 'team' && (
        <>
          <SectionHeader title="Team" subtitle={branch}
            action={ws.can('USER_CREATE') && <button className="primary" onClick={() => setForm({ kind: 'member' })}>+ Add member</button>} />
          <TeamTable ws={ws} members={ws.members} showBranch={false} filterable />
        </>
      )}
      {section === 'customers' && (
        <>
          <SectionHeader title="Customers" subtitle={branch}
            action={ws.can('CUSTOMER_CREATE') && <button className="primary" onClick={() => setForm({ kind: 'customer' })}>+ Add customer</button>} />
          <CustomersTable ws={ws} showBranch={false} searchable
            onAddVehicle={ws.can('VEHICLE_CREATE') ? (id) => setForm({ kind: 'vehicle', customerId: id }) : undefined} />
        </>
      )}
      {section === 'vehicles' && (
        <>
          <SectionHeader title="Vehicles" subtitle={branch}
            action={ws.can('VEHICLE_CREATE') && <button className="primary" onClick={() => setForm({ kind: 'vehicle' })}>+ Add vehicle</button>} />
          <VehiclesTable ws={ws} showBranch={false} searchable />
        </>
      )}
      {section === 'appointments' && (
        <>
          <SectionHeader title="Appointments" subtitle="Service bookings from the customer app. Confirm or decline: the customer is notified." />
          <AppointmentsTable ws={ws} data={appointments} showBranch={false} />
        </>
      )}
      <FormHost ws={ws} form={form} setForm={setForm} onSaved={(to) => to !== 'workshops' && setSection(to)} />
    </Shell>
  );
}
