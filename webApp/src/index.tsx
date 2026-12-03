import React from 'react';
import ReactDOM from 'react-dom/client';
import { App } from './App.tsx';
import { JobLinkPage } from './pages/JobLinkPage.tsx';
import './styles.css';

const rootElement = document.getElementById('root');
if (!rootElement) throw new Error('Failed to find the root element');

// Customers open /v/{token} from the link they're texted; everything else is the staff portal.
const link = window.location.pathname.match(/^\/v\/([A-Za-z0-9_-]+)\/?$/);

ReactDOM.createRoot(rootElement).render(
  <React.StrictMode>
    {link ? <JobLinkPage token={link[1]} /> : <App />}
  </React.StrictMode>,
);
