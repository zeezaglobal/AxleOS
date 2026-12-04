import { FormEvent, useEffect, useState } from 'react';
import { CustomerJobView, errorMessage, formatRupees, isVideoExpired, JOB_STAGE_LABELS, JobStage, JobVideo, linkApi, videoSrc } from '../api.ts';
import { ErrorText, SubmitButton } from '../components/ui.tsx';

/**
 * The page a customer opens from the email, text or push: /v/{token}. No sign-in to watch; answering the
 * quote needs a code sent to the customer's email (or, without one, their phone by WhatsApp or SMS),
 * so a forwarded link can't approve work.
 */
export function JobLinkPage({ token }: { token: string }) {
  const [job, setJob] = useState<CustomerJobView | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);

  useEffect(() => {
    linkApi.job(token).then(setJob).catch((e) => setLoadError(errorMessage(e)));
  }, [token]);

  if (loadError) return <div className="link-page"><div className="card"><h1>AxleOS</h1><p className="error">{loadError}</p></div></div>;
  if (!job) return <div className="center muted">Loading…</div>;

  const liveVideos = job.videos.filter((v) => !isVideoExpired(v));
  const intro = liveVideos.find((v) => v.kind === 'INTRO');
  const inspections = liveVideos.filter((v) => v.kind === 'INSPECTION');
  const final = liveVideos.find((v) => v.kind === 'FINAL');

  return (
    <div className="link-page">
      <div>
        <div className="brand">AxleOS · {job.workshopName}</div>
        <h1 className="mono plate">{job.registrationNumber}</h1>
        <p className="muted subtitle">{job.vehicleName} · your mechanic is {job.mechanicName}</p>
      </div>
      <Steps stage={job.stage} />

      {final && <VideoCard title="The finished work" text={`${job.mechanicName} fixed your vehicle. It's ready for pickup.`} video={final} />}
      {job.quote && <QuoteCard job={job} token={token} onAnswered={setJob} />}
      {inspections.map((v, i) => (
        <VideoCard key={v.id} title={inspections.length > 1 ? `What ${job.mechanicName} found (${i + 1})` : `What ${job.mechanicName} found`} video={v} />
      ))}
      {intro && <VideoCard title={`Meet ${job.mechanicName}`} text="Your mechanic for this visit." video={intro} />}
      {!intro && <div className="card muted">{job.mechanicName} will send a short video introducing themself soon.</div>}

      <p className="muted small">You can also follow this in the AxleOS app: sign in with {job.maskedEmail || `the number ${job.maskedPhone}`}.</p>
    </div>
  );
}

const ORDER: JobStage[] = ['ASSIGNED', 'INTRODUCED', 'QUOTE_SENT', 'QUOTE_ACCEPTED', 'COMPLETED'];

function Steps({ stage }: { stage: JobStage }) {
  const now = ORDER.indexOf(stage === 'CHANGES_REQUESTED' ? 'QUOTE_SENT' : stage);
  return (
    <div className="steps">
      {ORDER.map((s, i) => (
        <span key={s} className={'step' + (i < now || stage === 'COMPLETED' ? ' done' : i === now ? ' now' : '')}>
          {s === 'QUOTE_SENT' && stage === 'CHANGES_REQUESTED' ? JOB_STAGE_LABELS.CHANGES_REQUESTED : JOB_STAGE_LABELS[s]}
        </span>
      ))}
    </div>
  );
}

function VideoCard({ title, text, video }: { title: string; text?: string; video: JobVideo }) {
  return (
    <div className="card">
      <h2 style={{ margin: 0 }}>{title}</h2>
      {text && <p className="muted" style={{ margin: '4px 0 0' }}>{text}</p>}
      <video controls playsInline preload="metadata" src={videoSrc(video)} />
    </div>
  );
}

type Answer = { accept: true } | { accept: false; comment: string };

function QuoteCard({ job, token, onAnswered }: { job: CustomerJobView; token: string; onAnswered: (job: CustomerJobView) => void }) {
  const quote = job.quote!;
  const [answer, setAnswer] = useState<Answer | null>(null);
  const [changes, setChanges] = useState<string | null>(null);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const waiting = job.stage === 'QUOTE_SENT' && quote.status === 'PENDING';

  /** Emails the code, then asks for it. */
  async function start(next: Answer) {
    setBusy(true);
    setError(null);
    try {
      await linkApi.requestCode(token);
      setAnswer(next);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  async function confirm(e: FormEvent) {
    e.preventDefault();
    if (!answer) return;
    setBusy(true);
    setError(null);
    try {
      onAnswered(await linkApi.respond(token, { code, accept: answer.accept, comment: answer.accept ? '' : answer.comment }));
      setAnswer(null);
      setChanges(null);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="card">
      <h2 style={{ margin: 0 }}>{quote.version > 1 ? 'Updated quote' : 'Quote'}</h2>
      <table className="quote-lines">
        <tbody>
          {quote.items.map((item, i) => (
            <tr key={i}><td>{item.description}</td><td className="right">{formatRupees(item.amount)}</td></tr>
          ))}
          <tr className="total"><td>Total</td><td className="right">{formatRupees(quote.total)}</td></tr>
        </tbody>
      </table>
      {quote.note && <p className="muted">{quote.note}</p>}

      {quote.status === 'ACCEPTED' && <p className="notice">You accepted this quote. {job.mechanicName} is on it.</p>}
      {quote.status === 'CHANGES_REQUESTED' && (
        <p className="notice">You asked: “{quote.customerComment}”. {job.mechanicName} will send an updated quote.</p>
      )}

      {waiting && !answer && changes === null && (
        <div className="form-actions" style={{ justifyContent: 'stretch' }}>
          <button onClick={() => setChanges('')} disabled={busy} style={{ flex: 1 }}>Request changes</button>
          <button className="primary" onClick={() => start({ accept: true })} disabled={busy} style={{ flex: 1 }}>
            {busy ? 'Please wait…' : `Accept ${formatRupees(quote.total)}`}
          </button>
        </div>
      )}

      {waiting && !answer && changes !== null && (
        <form className="form" onSubmit={(e) => { e.preventDefault(); if (changes.trim()) void start({ accept: false, comment: changes.trim() }); else setError('Tell the mechanic what to change'); }}>
          <label className="field">
            <span className="field-label">What should change?</span>
            <textarea rows={3} maxLength={500} value={changes} onChange={(e) => setChanges(e.target.value)} autoFocus />
          </label>
          <div className="form-actions">
            <button type="button" onClick={() => setChanges(null)} disabled={busy}>Cancel</button>
            <SubmitButton busy={busy}>Continue</SubmitButton>
          </div>
        </form>
      )}

      {answer && (
        <form className="form" onSubmit={confirm}>
          <p>{job.maskedEmail ? `We emailed a 6-digit code to ${job.maskedEmail}.` : `We sent a 6-digit code to ${job.maskedPhone} on WhatsApp or by SMS.`} Enter it to {answer.accept ? `accept ${formatRupees(quote.total)}` : 'send your request'}.</p>
          <input className="code-input" inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={code} autoFocus
            onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))} aria-label="Code" />
          <div className="form-actions">
            <button type="button" onClick={() => { setAnswer(null); setCode(''); }} disabled={busy}>Back</button>
            <SubmitButton busy={busy}>Confirm</SubmitButton>
          </div>
        </form>
      )}
      <ErrorText error={error} />
    </div>
  );
}
