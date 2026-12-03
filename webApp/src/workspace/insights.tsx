import { useMemo } from 'react';
import { formatRupees, Job, JOB_STAGE_LABELS, JobStage, Quote, VEHICLE_STATUSES } from '../api.ts';
import { BarList, ChartCard, ColumnChart, lastWeeks, SERIES_1, SERIES_2 } from './charts.tsx';
import { Workspace } from './useWorkspace.ts';
import { StatCard, Stats } from './widgets.tsx';

const DAY = 24 * 60 * 60 * 1000;
const WEEKS = 8;
const STAGES: JobStage[] = ['ASSIGNED', 'INTRODUCED', 'QUOTE_SENT', 'CHANGES_REQUESTED', 'QUOTE_ACCEPTED', 'COMPLETED'];
const OPEN = { ...SERIES_1, name: 'Open' };
const DONE = { ...SERIES_2, name: 'Done' };

const accepted = (job: Job): Quote | undefined => job.quotes.find((q) => q.status === 'ACCEPTED');
const pending = (job: Job): Quote | undefined => job.quotes.find((q) => q.status === 'PENDING');
const percent = (part: number, whole: number) => (whole === 0 ? '—' : `${Math.round((part / whole) * 100)}%`);

/**
 * The business page's money and workflow numbers, worked out from the jobs, quotes and vehicles
 * the dashboard has already loaded for the branch (or branches) in view.
 */
export function BusinessInsights({ ws }: { ws: Workspace }) {
  const m = useMemo(() => {
    const now = Date.now();
    const monthAgo = now - 30 * DAY;
    const acceptedQuotes = ws.jobs.map(accepted).filter((q): q is Quote => !!q);
    const approved = acceptedQuotes.reduce((sum, q) => sum + q.total, 0);
    const approvedMonth = acceptedQuotes.filter((q) => (q.respondedAt ?? q.createdAt) >= monthAgo).reduce((sum, q) => sum + q.total, 0);
    const waiting = ws.jobs.map(pending).filter((q): q is Quote => !!q);
    const answered = ws.jobs.flatMap((j) => j.quotes).filter((q) => q.status === 'ACCEPTED' || q.status === 'CHANGES_REQUESTED');
    const open = ws.jobs.filter((j) => j.stage !== 'COMPLETED');
    const doneMonth = ws.jobs.filter((j) => j.stage === 'COMPLETED' && j.updatedAt >= monthAgo);

    const weeks = lastWeeks(WEEKS, now);
    const inWeek = (t: number, w: { start: number; end: number }) => t >= w.start && t < w.end;
    const checkIns = weeks.map((w) => ({ label: w.label, value: ws.vehicles.filter((v) => inWeek(v.createdAt, w)).length }));
    const approvedByWeek = weeks.map((w) => ({
      label: w.label,
      value: acceptedQuotes.filter((q) => inWeek(q.respondedAt ?? q.createdAt, w)).reduce((sum, q) => sum + q.total, 0),
    }));

    const byStatus = VEHICLE_STATUSES.map((s) => ({ label: s.label, values: [ws.vehicles.filter((v) => v.status === s.id).length] }));
    const byStage = STAGES.map((s) => ({ label: JOB_STAGE_LABELS[s], values: [ws.jobs.filter((j) => j.stage === s).length] }));

    const mechanics = new Map<string, { name: string; open: number; done: number }>();
    for (const job of ws.jobs) {
      const row = mechanics.get(job.mechanicId) ?? { name: job.mechanicName, open: 0, done: 0 };
      if (job.stage === 'COMPLETED') row.done++; else row.open++;
      mechanics.set(job.mechanicId, row);
    }
    const workload = [...mechanics.values()]
      .sort((a, b) => b.open + b.done - (a.open + a.done))
      .map((r) => ({ label: r.name, values: [r.open, r.done] }));

    return {
      approved, approvedMonth, acceptedCount: acceptedQuotes.length,
      waitingTotal: waiting.reduce((sum, q) => sum + q.total, 0), waitingCount: waiting.length,
      answered: answered.length, answeredAccepted: answered.filter((q) => q.status === 'ACCEPTED').length,
      open: open.length, doneMonth: doneMonth.length,
      ready: ws.vehicles.filter((v) => v.status === 'READY').length,
      checkIns, approvedByWeek, byStatus, byStage, workload,
    };
  }, [ws.jobs, ws.vehicles]);

  const range = `Last ${WEEKS} weeks`;
  return (
    <>
      <h2>Work and money</h2>
      <Stats>
        <StatCard label="Approved work" value={formatRupees(m.approved)}
          hint={`${m.acceptedCount} accepted quote${m.acceptedCount === 1 ? '' : 's'} · ${formatRupees(m.approvedMonth)} in 30 days`} />
        <StatCard label="Awaiting approval" value={formatRupees(m.waitingTotal)}
          hint={`${m.waitingCount} quote${m.waitingCount === 1 ? '' : 's'} with customers`} />
        <StatCard label="Average job" value={m.acceptedCount ? formatRupees(Math.round(m.approved / m.acceptedCount)) : '—'}
          hint="Per accepted quote" />
        <StatCard label="Quotes accepted" value={percent(m.answeredAccepted, m.answered)}
          hint={`${m.answeredAccepted} of ${m.answered} answered quotes`} />
        <StatCard label="Open jobs" value={m.open} hint={`${m.doneMonth} finished in 30 days`} />
        <StatCard label="Ready for pickup" value={m.ready} hint="Vehicles waiting for their owner" />
      </Stats>

      <div className="charts">
        <ChartCard title="Vehicles checked in" subtitle={`${range}, per week`}
          table={{ head: ['Week of', 'Vehicles'], rows: m.checkIns.map((d) => [d.label, d.value]) }}>
          <ColumnChart data={m.checkIns} format={String} empty="No vehicles checked in during the last 8 weeks." />
        </ChartCard>
        <ChartCard title="Approved work" subtitle={`${range}, by the week the customer accepted`}
          table={{ head: ['Week of', 'Approved'], rows: m.approvedByWeek.map((d) => [d.label, formatRupees(d.value)]) }}>
          <ColumnChart data={m.approvedByWeek} format={formatRupees} empty="No quotes accepted in the last 8 weeks." />
        </ChartCard>
        <ChartCard title="Vehicles by status" subtitle="Right now"
          table={{ head: ['Status', 'Vehicles'], rows: m.byStatus.map((r) => [r.label, r.values[0]]) }}>
          <BarList rows={m.byStatus} series={[SERIES_1]} />
        </ChartCard>
        <ChartCard title="Job pipeline" subtitle="Where every job is now"
          table={{ head: ['Stage', 'Jobs'], rows: m.byStage.map((r) => [r.label, r.values[0]]) }}>
          <BarList rows={m.byStage} series={[SERIES_1]} />
        </ChartCard>
        <ChartCard title="Mechanic workload" subtitle="Jobs per mechanic" series={[OPEN, DONE]}
          table={{ head: ['Mechanic', 'Open', 'Done'], rows: m.workload.map((r) => [r.label, r.values[0], r.values[1]]) }}>
          <BarList rows={m.workload} series={[OPEN, DONE]} />
        </ChartCard>
      </div>
    </>
  );
}
