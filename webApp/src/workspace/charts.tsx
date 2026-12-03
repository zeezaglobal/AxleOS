import { ReactNode, useState } from 'react';

/*
 * Small charts for the dashboards, in plain HTML and CSS (no chart library).
 * Colors: one blue for single-series charts; blue then orange when a chart has two series
 * (validated for color-blind separation; orange is light on white, so every chart shows its
 * values as text and has a table view).
 */

export interface Series { name: string; color: string }

export const SERIES_1: Series = { name: '', color: 'var(--series-1)' };
export const SERIES_2: Series = { name: '', color: 'var(--series-2)' };

/** A chart with a title, an optional legend, and a button that swaps it for a table of the same numbers. */
export function ChartCard(props: {
  title: string;
  subtitle?: string;
  series?: Series[];
  table: { head: string[]; rows: (string | number)[][] };
  children: ReactNode;
}) {
  const [asTable, setAsTable] = useState(false);
  return (
    <section className="chart-card">
      <header className="chart-head">
        <div>
          <h3>{props.title}</h3>
          {props.subtitle && <p className="muted small">{props.subtitle}</p>}
        </div>
        <button className="link small" onClick={() => setAsTable(!asTable)} aria-pressed={asTable}>
          {asTable ? 'Chart' : 'Table'}
        </button>
      </header>
      {props.series && props.series.length > 1 && !asTable && (
        <div className="legend">
          {props.series.map((s) => <span key={s.name}><i style={{ background: s.color }} />{s.name}</span>)}
        </div>
      )}
      {asTable ? (
        <table className="chart-table">
          <thead><tr>{props.table.head.map((h, i) => <th key={h} className={i > 0 ? 'right' : undefined}>{h}</th>)}</tr></thead>
          <tbody>
            {props.table.rows.map((row, r) => (
              <tr key={r}>{row.map((cell, i) => <td key={i} className={i > 0 ? 'right' : undefined}>{cell}</td>)}</tr>
            ))}
          </tbody>
        </table>
      ) : props.children}
    </section>
  );
}

/**
 * Vertical bars over time, one series. Hovering or focusing a bar shows its value; the largest
 * value and the latest one are labeled so the chart reads without hovering.
 */
export function ColumnChart({ data, format, empty }: {
  data: { label: string; value: number }[];
  format: (n: number) => string;
  empty?: string;
}) {
  const max = Math.max(0, ...data.map((d) => d.value));
  if (max === 0) return <p className="muted chart-empty">{empty ?? 'Nothing yet in this period.'}</p>;
  const peak = data.findIndex((d) => d.value === max);
  return (
    <div className="columns" role="img" aria-label={data.map((d) => `${d.label}: ${format(d.value)}`).join(', ')}>
      {data.map((d, i) => {
        const labeled = i === peak || i === data.length - 1;
        return (
          <div key={d.label} className="column" tabIndex={0} aria-label={`${d.label}: ${format(d.value)}`}>
            <span className="tip">{d.label}<strong>{format(d.value)}</strong></span>
            <div className="column-plot">
              {labeled && d.value > 0 && <span className="column-value">{format(d.value)}</span>}
              <div className="column-bar" style={{ height: `${(d.value / max) * 100}%` }} />
            </div>
            {/* Every other week, counting back from the latest, so labels never collide; the tooltip has each one. */}
            <span className="column-label">{(data.length - 1 - i) % 2 === 0 ? d.label : ''}</span>
          </div>
        );
      })}
    </div>
  );
}

/**
 * Horizontal bars for categories. Each row can stack up to two series (with a 2px gap between
 * segments); the row's total is printed at the end of the bar.
 */
export function BarList({ rows, series, format = String }: {
  rows: { label: string; values: number[] }[];
  series: Series[];
  format?: (n: number) => string;
}) {
  const totals = rows.map((r) => r.values.reduce((a, b) => a + b, 0));
  const max = Math.max(0, ...totals);
  if (max === 0) return <p className="muted chart-empty">Nothing here yet.</p>;
  return (
    <div className="bars">
      {rows.map((row, r) => {
        const describe = series.length > 1
          ? row.values.map((v, i) => `${series[i].name} ${format(v)}`).join(' · ')
          : format(totals[r]);
        return (
          <div key={row.label} className="bar-row" tabIndex={0} aria-label={`${row.label}: ${describe}`}>
            <span className="bar-label">{row.label}</span>
            <div className="bar-track">
              <div className="bar-fill" style={{ width: `${(totals[r] / max) * 100}%` }}>
                {row.values.map((v, i) => v > 0 && (
                  <span key={i} className="bar-seg" style={{ flexGrow: v, background: series[i].color }} />
                ))}
              </div>
              <span className="bar-value">{format(totals[r])}</span>
            </div>
            <span className="tip">{row.label}<strong>{describe}</strong></span>
          </div>
        );
      })}
    </div>
  );
}

const DAY = 24 * 60 * 60 * 1000;

/** The last [count] 7-day windows ending today, oldest first, labeled by their first day ("12 Nov"). */
export function lastWeeks(count: number, now = Date.now()): { start: number; end: number; label: string }[] {
  const today = new Date(now);
  today.setHours(0, 0, 0, 0);
  const end = today.getTime() + DAY;
  return Array.from({ length: count }, (_, i) => {
    const start = end - (count - i) * 7 * DAY;
    return {
      start,
      end: start + 7 * DAY,
      label: new Date(start).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' }),
    };
  });
}
