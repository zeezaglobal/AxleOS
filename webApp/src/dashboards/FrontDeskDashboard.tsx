import { useState } from 'react';
import { AppointmentsTable, useAppointments } from '../workspace/appointments.tsx';
import { FormHost, FormKind } from '../workspace/forms.tsx';
import { Shell } from '../workspace/Shell.tsx';
import { since, startOfToday, useWorkspace } from '../workspace/useWorkspace.ts';
import { CustomersTable, LookupPanel, SectionHeader, StatCard, Stats, VehiclesTable } from '../workspace/widgets.tsx';
import { DashboardProps } from './common.tsx';

type Section = 'reception' | 'customers' | 'vehicles' | 'appointments';

/** Reception: find a customer by mobile, name or plate, and check walk-ins in quickly. */
export function FrontDeskDashboard({ user, onLogout, onSessionExpired }: DashboardProps) {
  const ws = useWorkspace(user, onSessionExpired, { allBranches: false });
  const [section, setSection] = useState<Section>('reception');
  const [form, setForm] = useState<FormKind | null>(null);
  const appointments = useAppointments(ws);
  const today = startOfToday();
  const checkedInToday = since(ws.vehicles, today);
  const addVehicleFor = ws.can('VEHICLE_CREATE') ? (id: string) => setForm({ kind: 'vehicle', customerId: id }) : undefined;

  return (
    <Shell ws={ws} title="Front desk" active={section} onSelect={setSection} onLogout={onLogout}
      sections={[
        { id: 'reception', label: 'Reception' },
        { id: 'appointments', label: 'Appointments', count: appointments.waiting },
        { id: 'customers', label: 'Customers', count: ws.customers.length },
        { id: 'vehicles', label: 'Vehicles', count: ws.vehicles.length },
      ]}>
      {section === 'reception' && (
        <>
          <SectionHeader title="Reception" subtitle="Search first: returning customers and their vehicles show up instantly." />
          <LookupPanel ws={ws} mode="everything" placeholder="Mobile number, name or number plate" onAddVehicle={addVehicleFor}
            action={ws.can('VEHICLE_CREATE') && <button className="primary big" onClick={() => setForm({ kind: 'walkin' })}>+ New walk-in</button>} />
          <Stats>
            <StatCard label="Checked in today" value={checkedInToday.length} />
            <StatCard label="New customers today" value={since(ws.customers, today).length} />
          </Stats>
          <h2>Today's check-ins</h2>
          <VehiclesTable ws={ws} vehicles={checkedInToday} showBranch={false} empty="No check-ins yet today" />
        </>
      )}
      {section === 'customers' && (
        <>
          <SectionHeader title="Customers"
            action={ws.can('CUSTOMER_CREATE') && <button className="primary" onClick={() => setForm({ kind: 'customer' })}>+ Add customer</button>} />
          <CustomersTable ws={ws} showBranch={false} searchable onAddVehicle={addVehicleFor} />
        </>
      )}
      {section === 'vehicles' && (
        <>
          <SectionHeader title="Vehicles"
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
      <FormHost ws={ws} form={form} setForm={setForm}
        onSaved={(to) => setSection(to === 'vehicles' && section === 'reception' ? 'reception' : to === 'customers' ? 'customers' : 'vehicles')} />
    </Shell>
  );
}
