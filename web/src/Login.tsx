import { useState } from 'preact/hooks';
import { signIn } from './api';

export function Login({ onSignedIn }: { onSignedIn: () => void }) {
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (event: Event) => {
    event.preventDefault();
    setBusy(true);
    const problem = await signIn(password).catch(() => 'Geen verbinding met de server.');
    setBusy(false);
    if (problem) setError(problem);
    else onSignedIn();
  };

  return (
    <main class="login">
      <form class="card" onSubmit={submit}>
        <h1>Geen regen aub</h1>
        <p>Log in om de regenradar te zien.</p>
        <input
          type="password"
          autocomplete="current-password"
          placeholder="Wachtwoord"
          value={password}
          onInput={(e) => setPassword((e.target as HTMLInputElement).value)}
          autofocus
        />
        {error && <p class="error">{error}</p>}
        <button type="submit" disabled={busy || !password}>
          {busy ? 'Bezig…' : 'Inloggen'}
        </button>
      </form>
    </main>
  );
}
