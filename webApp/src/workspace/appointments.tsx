import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, Appointment, APPOINTMENT_STATUS_LABELS } from '../api.ts';
import { EmptyState, ErrorText, Modal, SubmitButton } from '../components/ui.tsx';
import { Workspace } from './useWorkspace.ts';

/** Upcoming appointments customers booked from the app; loads them for the branch in view. */
export function useAppointments(ws: Workspace) {
  const [appointments, setAppointments] = useState<Appointment[]>([]);
  const [error, setError] = useState<string | null>(null);
  const load = useCallback(async () => {
    if (!ws.ready || !ws.can('VEHICLE_READ')) return;
    try {
      setAppointments(await api.appointments(ws.scope));
      setError(null);
    } catch (e) {
      setError(ws.handle(e));
    }
  }, [ws.ready, ws.scope, ws.can, ws.handle]);
  useEffect(() => { void load(); }, [load]);
  const replace = (a: Appointment) => setAppointments((list) => list.map((x) => (x.id === a.id ? a : x)));
  const waiting = appointments.filter((a) => a.status === 'REQUESTED').length;
  return { appointments, error, reload: load, replace, waiting };
}

export type Appointments = ReturnType<typeof useAppointments>;

/** "2026-12-10" → "Thu, 10 Dec 2026". */
function formatDay(date: string): string {
  const [y, m, d] = date.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(undefined, {
    weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC',
  });
}

/** "14:30" → "2:30 PM". */
function formatTime(time: string): string {
  const [h, m] = time.split(':').map(Number);
  return `${h % 12 === 0 ? 12 : h % 12}:${String(m).padStart(2, '0')} ${h < 12 ? 'AM' : 'PM'}`;
}

const statusClass: Record<Appointment['status'], string> = {
  REQUESTED: 'status status-waiting-for-parts',
  CONFIRMED: 'status status-ready',
  DECLINED: 'status status-delivered',
  CANCELLED: 'status status-delivered',
};

export function AppointmentsTable({ ws, data, showBranch }: { ws: Workspace; data: Appointments; showBranch: boolean }) {
  const [answering, setAnswering] = useState<{ appointment: Appointment; confirm: boolean } | null>(null);
  const canAnswer = ws.can('JOB_ASSIGN');
  return (
    <>
      <div className="toolbar"><button onClick={() => void data.reload()}>Refresh</button></div>
      <ErrorText error={data.error} />
      {data.appointments.length === 0 ? (
        <EmptyState title="No upcoming appointments">
          <p className="muted">Customers book their next service from the AxleOS app. Requests show up here to confirm.</p>
        </EmptyState>
      ) : (
        <table>
          <thead>
            <tr>
              <th>When</th><th>Vehicle</th><th>Customer</th><th>Needs</th><th>Status</th>{showBranch && <th>Branch</th>}
              {canAnswer && <th />}
            </tr>
          </thead>
          <tbody>
            {data.appointments.map((a) => (
              <tr key={a.id}>
                <td><strong>{formatDay(a.date)}</strong><div className="muted small">{formatTime(a.time)}</div></td>
                <td><span className="mono plate">{a.registrationNumber}</span><div className="muted small">{a.vehicleName}</div></td>
                <td>{a.customerName} <span className="muted mono small">{a.customerPhone}</span></td>
                <td>{a.note || <span className="muted">—</span>}</td>
                <td>
                  <span className={statusClass[a.status]}>{APPOINTMENT_STATUS_LABELS[a.status]}</span>
                  {a.staffNote && <div className="muted small status-note" title={a.staffNote}>{a.staffNote}</div>}
                </td>
                {showBranch && <td>{ws.branchName(a.branchId)}</td>}
                {canAnswer && (
                  <td className="right row-actions">
                    {a.status === 'REQUESTED' && <button className="primary" onClick={() => setAnswering({ appointment: a, confirm: true })}>Confirm</button>}
                    {(a.status === 'REQUESTED' || a.status === 'CONFIRMED') &&
                      <button onClick={() => setAnswering({ appointment: a, confirm: false })}>Decline</button>}
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {answering && (
        <AnswerModal ws={ws} {...answering} onClose={() => setAnswering(null)}
          onDone={(a) => { data.replace(a); setAnswering(null); ws.notify(`${a.registrationNumber}: appointment ${a.status === 'CONFIRMED' ? 'confirmed' : 'declined'}. The customer was notified.`); }} />
      )}
    </>
  );
}

function AnswerModal(props: { ws: Workspace; appointment: Appointment; confirm: boolean; onClose: () => void; onDone: (a: Appointment) => void }) {
  const { appointment: a, confirm } = props;
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      props.onDone(await api.updateAppointment(a.id, confirm ? 'CONFIRMED' : 'DECLINED', note.trim()));
    } catch (err) {
      setError(props.ws.handle(err));
      setBusy(false);
    }
  };
  return (
    <Modal title={confirm ? 'Confirm appointment' : 'Decline appointment'} busy={busy} onClose={props.onClose}
      subtitle={`${a.registrationNumber} · ${a.customerName} · ${formatDay(a.date)}, ${formatTime(a.time)}`}>
      <form className="form" onSubmit={submit}>
        <label className="field">
          <span className="field-label">{confirm ? 'Note for the customer (optional)' : 'Why? (sent to the customer)'}</span>
          <textarea value={note} maxLength={300} rows={3} onChange={(e) => setNote(e.target.value)}
            placeholder={confirm ? 'e.g. Please bring the service book' : 'e.g. Fully booked that day; mornings next week are free'} />
        </label>
        <ErrorText error={error} />
        <SubmitButton busy={busy}>{confirm ? 'Confirm and notify' : 'Decline and notify'}</SubmitButton>
      </form>
    </Modal>
  );
}
