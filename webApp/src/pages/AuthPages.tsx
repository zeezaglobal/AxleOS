import { FormEvent, ReactNode, useState } from 'react';
import { api, errorMessage, User } from '../api.ts';
import { ErrorText, Field, SubmitButton } from '../components/ui.tsx';

function AuthCard(props: { title: string; subtitle: string; children: ReactNode }) {
  return (
    <main className="auth">
      <div className="auth-card">
        <div className="brand"><img src="/axleos-icon.png" alt="" className="brand-icon" />AxleOS</div>
        <h1>{props.title}</h1>
        <p className="muted">{props.subtitle}</p>
        {props.children}
      </div>
    </main>
  );
}

export function LoginPage(props: { onSignedIn: (u: User) => void; onRegister: () => void; notice: string | null }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(props.notice);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!email.trim() || !password) return setError('Enter your email and password');
    setBusy(true);
    setError(null);
    try {
      props.onSignedIn(await api.login(email.trim(), password));
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <AuthCard title="Sign in" subtitle="Workshop portal for owners, managers and staff.">
      <form onSubmit={submit} className="form">
        <Field label="Email" type="email" value={email} onChange={setEmail} autoComplete="username" autoFocus />
        <Field label="Password" type="password" value={password} onChange={setPassword} autoComplete="current-password" />
        <ErrorText error={error} />
        <SubmitButton busy={busy}>Sign in</SubmitButton>
      </form>
      <button className="link" onClick={props.onRegister}>New workshop? Create an account</button>
      <p className="muted small">Customers: use the AxleOS mobile app.</p>
    </AuthCard>
  );
}

export function RegisterPage(props: { onSignedIn: (u: User) => void; onLogin: () => void }) {
  const [form, setForm] = useState({ name: '', email: '', password: '', confirm: '', branchName: '', branchAddress: '' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const set = (key: keyof typeof form) => (value: string) => setForm((f) => ({ ...f, [key]: value }));

  async function submit(e: FormEvent) {
    e.preventDefault();
    const problem =
      !form.name.trim() ? 'Enter your name'
      : !form.email.trim() ? 'Enter your email'
      : form.password.length < 8 ? 'Password must be at least 8 characters'
      : form.password !== form.confirm ? "Passwords don't match"
      : !form.branchName.trim() ? 'Enter your workshop name'
      : null;
    if (problem) return setError(problem);
    setBusy(true);
    setError(null);
    try {
      props.onSignedIn(await api.register({
        name: form.name.trim(),
        email: form.email.trim(),
        password: form.password,
        branchName: form.branchName.trim(),
        branchAddress: form.branchAddress.trim(),
      }));
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <AuthCard title="Create your workshop" subtitle="You'll be the owner. Add your team after signing in.">
      <form onSubmit={submit} className="form">
        <Field label="Your name" value={form.name} onChange={set('name')} autoComplete="name" autoFocus />
        <Field label="Email" type="email" value={form.email} onChange={set('email')} autoComplete="username" />
        <Field label="Password" type="password" value={form.password} onChange={set('password')} hint="At least 8 characters" autoComplete="new-password" />
        <Field label="Confirm password" type="password" value={form.confirm} onChange={set('confirm')} autoComplete="new-password" />
        <Field label="Workshop name" value={form.branchName} onChange={set('branchName')} />
        <Field label="Address (optional)" value={form.branchAddress} onChange={set('branchAddress')} />
        <ErrorText error={error} />
        <SubmitButton busy={busy}>Create account</SubmitButton>
      </form>
      <button className="link" onClick={props.onLogin}>Already have an account? Sign in</button>
    </AuthCard>
  );
}
