import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { startHarness } from '../src/harness.ts';
import { accessToken } from './mcp-client.ts';

process.env.FSB_OIDC_COOKIE_KEYS = 'test-cookie-key-not-committed';

describe('connected agents page', { concurrency: false }, () => {
  test('GET /phone lists a binding and revoke closes the socket', async () => {
    const harness = await startHarness();
    try {
      const anonymous = await fetch(`${harness.url}/phone`);
      assert.equal(anonymous.status, 401);
      const token = await accessToken(harness);
      const first = await fetch(`${harness.url}/phone`, { headers: { authorization: `Bearer ${token}` } });
      const html = await first.text();
      assert.equal(html.includes('ff6b35'), true);
      assert.equal(html.includes(token), false);
      assert.equal(html.includes('data-surface="phone"'), true);
      const qrText = (html.match(/<pre data-qr>([^<]+)<\/pre>/)?.[1] ?? '{}').replaceAll('&quot;', '"').replaceAll('&amp;', '&');
      const qr = JSON.parse(qrText) as {
        purpose?: string;
        dial?: string;
        token?: string;
        name?: string;
        secret?: string;
      };
      assert.equal(qr.purpose, 'fsb-device-relay');
      assert.equal(qr.dial, `ws://127.0.0.1:${harness.port}/device`);
      assert.equal(qr.name, 'agent.example');
      assert.equal(qr.secret, undefined);
      assert.equal(html.includes(token), false);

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

      let closed = false;
      phone.addEventListener('close', () => {
        closed = true;
      });
      const revoked = await fetch(`${harness.url}/phone/revoke`, {
        method: 'POST',
        redirect: 'manual',
        headers: { authorization: `Bearer ${token}`, 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ deviceId }),
      });
      assert.equal(revoked.status, 303);
      await new Promise((resolve) => setTimeout(resolve, 50));
      assert.equal(closed, true);

      const dashboard = await fetch(`${harness.url}/dashboard`);
      const dash = await dashboard.text();
      assert.equal(dash.includes('data-surface="phone"'), false);
    } finally {
      await harness.close();
    }
  });
});
