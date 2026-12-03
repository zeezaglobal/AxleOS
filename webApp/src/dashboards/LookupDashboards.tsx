import { useState } from 'react';
import { Shell } from '../workspace/Shell.tsx';
import { since, startOfToday, useWorkspace } from '../workspace/useWorkspace.ts';
import { CustomersTable, LookupPanel, SectionHeader, StatCard, Stats, VehiclesTable } from '../workspace/widgets.tsx';
import { DashboardProps, firstName } from './common.tsx';

/** Mechanics: find a vehicle by its plate and see whose it is. Read-only. */
export function MechanicDashboard({ user, onLogout, onSessionExpired }: DashboardProps) {
  const ws = useWorkspace(user, onSessionExpired, { allBranches: false });
  const [section, setSection] = useState<'lookup' | 'vehicles'>('lookup');
  const today = since(ws.vehicles, startOfToday());

  return (
    <Shell ws={ws} title="Workshop floor" active={section} onSelect={setSection} onLogout={onLogout}
      sections={[
        { id: 'lookup', label: 'Vehicle lookup' },
        { id: 'vehicles', label: 'All vehicles', count: ws.vehicles.length },
      ]}>
      {section === 'lookup' && (
        <>
          <SectionHeader title={`Hi, ${firstName(user)}`} subtitle="Type a number plate to see the vehicle and its owner." />
          <LookupPanel ws={ws} mode="vehicles" placeholder="Number plate, e.g. KL07AB1234" />
          <Stats>
            <StatCard label="Vehicles in today" value={today.length} />
            <StatCard label="Vehicles on record" value={ws.vehicles.length} onClick={() => setSection('vehicles')} />
          </Stats>
          <h2>Vehicles in today</h2>
          <VehiclesTable ws={ws} vehicles={today} showBranch={false} empty="No vehicles checked in yet today" />
        </>
      )}
      {section === 'vehicles' && (
        <>
          <SectionHeader title="All vehicles" />
          <VehiclesTable ws={ws} showBranch={false} searchable />
        </>
      )}
    </Shell>
  );
}

/** Staff: look up customers and vehicles. Read-only. */
export function StaffDashboard({ user, onLogout, onSessionExpired }: DashboardProps) {
  const ws = useWorkspace(user, onSessionExpired, { allBranches: false });
  const [section, setSection] = useState<'lookup' | 'customers' | 'vehicles'>('lookup');

  return (
    <Shell ws={ws} title="Staff" active={section} onSelect={setSection} onLogout={onLogout}
      sections={[
        { id: 'lookup', label: 'Lookup' },
        { id: 'customers', label: 'Customers', count: ws.customers.length },
        { id: 'vehicles', label: 'Vehicles', count: ws.vehicles.length },
      ]}>
      {section === 'lookup' && (
        <>
          <SectionHeader title={`Hi, ${firstName(user)}`} subtitle="Find a customer or vehicle." />
          <LookupPanel ws={ws} mode="everything" placeholder="Mobile number, name or number plate" />
          <h2>Latest customers</h2>
          <CustomersTable ws={ws} showBranch={false} limit={5} />
        </>
      )}
      {section === 'customers' && (
        <>
          <SectionHeader title="Customers" />
          <CustomersTable ws={ws} showBranch={false} searchable />
        </>
      )}
      {section === 'vehicles' && (
        <>
          <SectionHeader title="Vehicles" />
          <VehiclesTable ws={ws} showBranch={false} searchable />
        </>
      )}
    </Shell>
  );
}
