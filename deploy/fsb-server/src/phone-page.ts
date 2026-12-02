import type { Express, Request, Response } from 'express';
import { listBindings, livePairingQr, mintPairingToken, revokeBinding } from '../../../vendor/fsb/mcp/src/relay/device-hub.ts';
import { lastConsentedAgentName, verifier } from './oauth.ts';

function page(port: number): string {
  const consented = lastConsentedAgentName();
  if (!livePairingQr(port) && consented) mintPairingToken(Date.now(), consented);
  const bindings = listBindings();
  const qr = livePairingQr(port) ?? '';
  const rows = bindings.map((binding) => (
    `<article class="card"><p>${escapeHtml(binding.displayName)}</p><p>${escapeHtml(binding.deviceId)}</p><p>${binding.connected ? 'Connected' : 'Not connected'}</p><p>Expires ${binding.expiresAt}</p><form method="post" action="/phone/revoke"><input type="hidden" name="deviceId" value="${escapeHtml(binding.deviceId)}"><button type="submit">Revoke</button></form></article>`
  )).join('');
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <title>Connected agents</title>
  <style>
    body { margin: 0; background: #fffdfb; color: #1f1a17; font-family: system-ui, sans-serif; }
    main { max-width: 40rem; margin: 2rem auto; padding: 1.5rem; }
    h1 { color: #ff6b35; font-weight: 400; }
    .card { border: 1px solid #e7dfd8; border-radius: 18px; padding: 1rem; margin: 1rem 0; box-shadow: none; }
    button { background: #ff6b35; color: #fffdfb; border: 0; border-radius: 12px; padding: 0.5rem 0.75rem; }
    pre { font-family: ui-monospace, monospace; white-space: pre-wrap; }
  </style>
</head>
<body>
  <main data-surface="phone">
    <h1>Connected agents</h1>
    ${rows || '<p>No phones are connected.</p>'}
    <h2>Pairing code</h2>
    <pre data-qr>${escapeHtml(qr)}</pre>
  </main>
</body>
</html>`;
}

function escapeHtml(value: string): string {
  return value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;');
}

async function requirePageAuth(req: Request, res: Response, next: () => void): Promise<void> {
  const header = req.headers.authorization;
  const token = typeof header === 'string' && header.startsWith('Bearer ') ? header.slice('Bearer '.length) : '';
  try {
    await verifier(token);
    next();
  } catch {
    res.status(401).type('application/json').json({ error: 'invalid_token' });
  }
}

export function attachPhonePage(app: Express, port: number): void {
  app.get('/phone', (req, res, next) => {
    void requirePageAuth(req, res, next);
  }, (_req: Request, res: Response) => {
    res.status(200).type('html').send(page(port));
  });
  app.post('/phone/revoke', (req, res, next) => {
    void requirePageAuth(req, res, next);
  }, expressUrlEncoded, (req: Request, res: Response) => {
    const deviceId = typeof req.body?.deviceId === 'string' ? req.body.deviceId : '';
    revokeBinding(deviceId);
    res.redirect(303, '/phone');
  });
}

function expressUrlEncoded(req: Request, res: Response, next: () => void): void {
  if (req.is('application/x-www-form-urlencoded') !== 'application/x-www-form-urlencoded') {
    next();
    return;
  }
  const chunks: Buffer[] = [];
  req.on('data', (chunk) => chunks.push(Buffer.from(chunk)));
  req.on('end', () => {
    const params = new URLSearchParams(Buffer.concat(chunks).toString('utf8'));
    req.body = Object.fromEntries(params.entries());
    next();
  });
}
