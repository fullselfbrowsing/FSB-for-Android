import { createHash } from 'node:crypto';
import { createRequire } from 'node:module';
import express, { type Express, type Request, type Response } from 'express';
import { listBindings, livePairingQr, mintPairingToken, revokeBinding } from '../../../vendor/fsb/mcp/src/relay/device-hub.ts';
import { clientDisplayName } from './consent.ts';
import { verifier, type VerifiedAccess } from './oauth.ts';
import { relayUrls } from './relay-urls.ts';

const require = createRequire(import.meta.url);
const qrCode = require('qrcode') as {
  toDataURL: (text: string, options: { width: number; margin: number }) => Promise<string>;
};

const dashboardScript = `(() => {
  const form = document.querySelector('form');
  const input = document.querySelector('input');
  const status = document.querySelector('[role=status]');
  const dashboard = document.querySelector('#devices');
  const rows = document.querySelector('#bindings');
  const image = document.querySelector('#pairing');
  const expiration = document.querySelector('#expires');
  let bearer = '';

  async function load() {
    const token = bearer;
    const response = await fetch('/phone', {
      headers: { authorization: 'Bearer ' + token },
      cache: 'no-store',
    });
    if (token !== bearer) return;
    if (!response.ok) throw new Error('dashboard unavailable');
    const data = await response.json();
    if (token !== bearer) return;
    image.src = data.pairing.image;
    expiration.textContent = 'Code expires at ' + new Date(data.pairing.expiresAt).toLocaleTimeString();
    rows.replaceChildren();
    if (data.bindings.length === 0) rows.textContent = 'No phones are connected.';
    for (const binding of data.bindings) {
      const card = document.createElement('article');
      card.className = 'card';
      const label = document.createElement('p');
      label.textContent = binding.displayName + ' · ' + (binding.connected ? 'Connected' : 'Not connected');
      const revoke = document.createElement('button');
      revoke.textContent = 'Revoke';
      revoke.addEventListener('click', async () => {
        revoke.disabled = true;
        try {
          const result = await fetch('/phone/revoke', {
            method: 'POST',
            headers: { authorization: 'Bearer ' + token, 'content-type': 'application/json' },
            body: JSON.stringify({ deviceId: binding.deviceId }),
          });
          if (!result.ok) throw new Error('revoke failed');
          if (token === bearer) await load();
        } catch {
          status.textContent = 'Could not revoke this connection.';
          revoke.disabled = false;
        }
      });
      card.append(label, revoke);
      rows.append(card);
    }
    dashboard.hidden = false;
    status.textContent = '';
  }

  function showError() {
    dashboard.hidden = true;
    image.removeAttribute('src');
    rows.replaceChildren();
    status.textContent = 'Could not load connected agents. Check the access token and try again.';
  }

  form.addEventListener('submit', (event) => {
    event.preventDefault();
    bearer = input.value.trim();
    input.value = '';
    dashboard.hidden = true;
    load().catch(showError);
  });
  document.querySelector('#refresh').addEventListener('click', () => load().catch(showError));
})();`;

const cspHash = createHash('sha256').update(dashboardScript).digest('base64');
const dashboardPage = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Connected agents</title>
  <style>
    body { margin: 0; background: #fffdfb; color: #1f1a17; font-family: system-ui, sans-serif; }
    main { max-width: 40rem; margin: 2rem auto; padding: 1.5rem; }
    h1 { color: #ff6b35; font-weight: 400; }
    .card { border: 1px solid #e7dfd8; border-radius: 18px; padding: 1rem; margin: 1rem 0; }
    button { background: #ff6b35; color: #1f1a17; border: 0; border-radius: 12px; padding: 0.5rem 0.75rem; }
    img { width: 288px; max-width: 100%; height: auto; }
  </style>
</head>
<body>
  <main data-surface="phone">
    <h1>Connected agents</h1>
    <form>
      <label for="bearer">MCP access token</label>
      <input id="bearer" type="password" autocomplete="off" required>
      <button type="submit">Connect</button>
    </form>
    <p role="status"></p>
    <section id="devices" hidden>
      <div id="bindings"></div>
      <h2>Pairing code</h2>
      <img id="pairing" alt="Phone pairing QR code" width="288" height="288">
      <p id="expires"></p>
      <button id="refresh" type="button">Refresh</button>
    </section>
  </main>
  <script>${dashboardScript}</script>
</body>
</html>`;

async function pageAccess(req: Request, resource: string): Promise<VerifiedAccess | undefined> {
  const header = req.headers.authorization;
  const match = /^Bearer ([^\s]+)$/i.exec(header ?? '');
  if (!match) return undefined;
  try {
    const access = await verifier(match[1]);
    return access.resource.href === resource ? access : undefined;
  } catch {
    return undefined;
  }
}

export function attachPhonePage(app: Express, origin: number | URL): void {
  const { resource, dial } = relayUrls(origin);
  app.use('/phone', (_req, res, next) => {
    res.set('Cache-Control', 'no-store');
    res.set('Referrer-Policy', 'no-referrer');
    res.set('Content-Security-Policy', `default-src 'none'; connect-src 'self'; img-src data:; script-src 'sha256-${cspHash}'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`);
    next();
  });
  app.get('/phone', async (req, res) => {
    if (!req.headers.authorization && req.headers.accept?.includes('text/html')) {
      res.status(200).type('html').send(dashboardPage);
      return;
    }
    const access = await pageAccess(req, resource);
    if (!access) {
      invalidToken(res);
      return;
    }
    try {
      const ownerId = access.extra.relayOwnerId;
      if (!livePairingQr(ownerId, dial)) mintPairingToken(ownerId, clientDisplayName(access.clientId));
      const payload = livePairingQr(ownerId, dial);
      if (!payload) {
        res.status(503).json({ error: 'pairing_unavailable' });
        return;
      }
      const code = JSON.parse(payload) as { exp: number };
      const image = await qrCode.toDataURL(payload, { width: 288, margin: 4 });
      res.status(200).json({
        bindings: listBindings(ownerId),
        pairing: { image, expiresAt: code.exp },
      });
    } catch {
      res.status(503).json({ error: 'pairing_unavailable' });
    }
  });
  app.post('/phone/revoke', express.json({ limit: '1kb' }), async (req, res) => {
    const access = await pageAccess(req, resource);
    if (!access) {
      invalidToken(res);
      return;
    }
    const deviceId = typeof req.body?.deviceId === 'string' ? req.body.deviceId : '';
    if (!revokeBinding(access.extra.relayOwnerId, deviceId)) {
      res.status(404).json({ error: 'binding_not_found' });
      return;
    }
    res.status(204).end();
  });
}

function invalidToken(res: Response): void {
  res.status(401).json({ error: 'invalid_token' });
}
