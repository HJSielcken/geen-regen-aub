import { render } from 'preact';
import { App } from './App';
import './styles.css';

// The demo build answers the page's requests with made-up data (src/demo.ts).
if (import.meta.env.MODE === 'demo') await import('./demo');

render(<App />, document.getElementById('app')!);
