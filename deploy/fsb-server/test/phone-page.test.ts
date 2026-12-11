import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { describe, test } from 'node:test';
import { startHarness } from '../src/harness.ts';
import { relayUrls } from '../src/relay-urls.ts';
import { accessToken, pairingFor } from './mcp-client.ts';

process.env.FSB_OIDC_COOKIE_KEYS = 'test-cookie-key-not-committed';

describe('connected agents page', { concurrency: false }, () => {
  test('GET /phone lists a binding and revoke closes the socket', async () => {
    const harness = await startHarness();
    try {
      const anonymous = await fetch(`${harness.url}/phone`);
      assert.equal(anonymous.status, 401);
      const browser = await fetch(`${harness.url}/phone`, { headers: { accept: 'text/html' } });
      const html = await browser.text();
      assert.equal(browser.status, 200);
      assert.match(browser.headers.get('content-security-policy') ?? '', /frame-ancestors 'none'/);
      assert.match(html, /<img id="pairing"/);
      assert.match(html, /type="password"/);
      assert.match(html, /ff6b35/);
      const token = await accessToken(harness);
      const first = await fetch(`${harness.url}/phone`, { headers: { authorization: `Bearer ${token}` } });
      assert.equal(first.status, 200);
      assert.equal(first.headers.get('cache-control'), 'no-store');
      const body = await first.text();
      assert.equal(body.includes(token), false);
      const data = JSON.parse(body);
      const qr = await pairingFor(harness, token, false);
      assert.equal(qr.purpose, 'fsb-device-relay');
      assert.equal(qr.dial, `ws://127.0.0.1:${harness.port}/device`);
      assert.equal(qr.name, 'agent.example');
      assert.equal(data.pairing.expiresAt, qr.exp);
      const QRCode = createRequire(import.meta.url)('qrcode');
      const expectedQr = await QRCode.toDataURL(JSON.stringify(qr), { width: 288, margin: 4 });
      assert.equal(data.pairing.image, expectedQr);

      const phone = new WebSocket(qr.dial!);
      await new Promise<void>((resolve, reject) => {
        phone.addEventListener('open', () => resolve(), { once: true });
        phone.addEventListener('error', () => reject(new Error('phone failed')), { once: true });
      });
      const paired = new Promise<string>((resolve) => {
        phone.addEventListener('message', (event) => resolve(String(event.data)), { once: true });
      });
      phone.send(JSON.stringify({ id: 'pair', type: 'device:pair', payload: { token: qr.token } }));
      const pairedText = await paired;
      const secret = JSON.parse(pairedText).payload.secret as string;
      assert.equal(typeof secret, 'string');
      const listed = await (await fetch(`${harness.url}/phone`, { headers: { authorization: `Bearer ${token}` } })).text();
      assert.equal(listed.includes(secret), false);
      assert.equal(listed.includes('agent.example'), true);
      const deviceId = JSON.parse(pairedText).payload.deviceId as string;
      assert.equal(listed.includes(deviceId), true);
      const other = await accessToken(harness);
      const otherList = await fetch(`${harness.url}/phone`, { headers: { authorization: `Bearer ${other}` } });
      assert.deepEqual((await otherList.json()).bindings, []);
      const rejected = await fetch(`${harness.url}/phone/revoke`, {
        method: 'POST',
        headers: { authorization: `Bearer ${other}`, 'content-type': 'application/json' },
        body: JSON.stringify({ deviceId }),
      });
      assert.equal(rejected.status, 404);

      let closed = false;
      phone.addEventListener('close', () => {
        closed = true;
      });
      const revoked = await fetch(`${harness.url}/phone/revoke`, {
        method: 'POST',
        headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
        body: JSON.stringify({ deviceId }),
      });
      assert.equal(revoked.status, 204);
      await new Promise((resolve) => setTimeout(resolve, 50));
      assert.equal(closed, true);

      const dashboard = await fetch(`${harness.url}/dashboard`);
      const dash = await dashboard.text();
      assert.equal(dash.includes('data-surface="phone"'), false);
    } finally {
      await harness.close();
    }
  });

  test('a public mount advertises its configured HTTPS resource and WSS dial', async () => {
    const publicOrigin = new URL('https://fsb-server.fly.dev');
    const harness = await startHarness({ publicOrigin });
    try {
      const metadata = await fetch(`${harness.url}/.well-known/oauth-protected-resource/mcp`);
      assert.deepEqual(await metadata.json(), {
        resource: 'https://fsb-server.fly.dev/mcp',
        authorization_servers: ['https://fsb-server.fly.dev/oauth'],
        bearer_methods_supported: ['header'],
      });
      assert.equal(relayUrls(publicOrigin).dial, 'wss://fsb-server.fly.dev/device');
      assert.throws(() => relayUrls(new URL('https://unconfigured.example')));
    } finally {
      await harness.close();
    }
  });
});
