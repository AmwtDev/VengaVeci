import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './app/App.tsx';
import { colors, cssVariable, type ColorToken } from './shared/theme/tokens.ts';
import '../styles.css';

// The colour tokens are defined once in TypeScript, checked for contrast by the
// tests, and handed to the CSS as custom properties here.
for (const token of Object.keys(colors) as ColorToken[]) {
  document.documentElement.style.setProperty(cssVariable(token), colors[token]);
}

createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>);
