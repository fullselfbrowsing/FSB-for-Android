import assert from 'node:assert/strict';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { startHarness, type Harness } from '../src/harness.ts';
import { accessToken, modernToolCall, pairingFor } from './mcp-client.ts';

process.env.FSB_OIDC_COOKIE_KEYS = 'test-cookie-key-not-committed';

const relayRoot = fileURLToPath(new URL('../../../vendor/fsb/mcp/src/relay/', import.meta.url));

function walk(dir: string, files: string[] = []): string[] {
  for (const entry of readdirSync(dir)) {
    const path = join(dir, entry);
    if (statSync(path).isDirectory()) walk(path, files);
    else files.push(path);
  }
  return files;
}

describe('invocation idempotency', { concurrency: false }, () => {
  test('relay modules do not import v2 packages or subclass the bridge', () => {
    for (const path of walk(relayRoot)) {
      const text = readFileSync(path, 'utf8');
      assert.equal(text.includes('@modelcontextprotocol/server'), false, path);
      assert.equal(text.includes('@modelcontextprotocol/node'), false, path);
      assert.equal(text.includes('zod/v4'), false, path);
      assert.equal(text.includes('WebSocketBridge'), false, path);
    }
  });

  test('a pairing token is consumed once and a device secret is not an MCP token', async () => {
    const harness = await startHarness();
    try {
      const mcp = await accessToken(harness);
      const minted = await pairingFor(harness, mcp);
      const first = await pair(harness, minted.token);
      const paired = JSON.parse(first.paired) as { type?: string; payload?: { deviceId?: string; secret?: string; expiresAt?: number } };
      assert.equal(paired.type, 'device:paired');
      assert.equal(typeof paired.payload?.deviceId, 'string');
      assert.equal(typeof paired.payload?.secret, 'string');
      assert.equal(typeof paired.payload?.expiresAt, 'number');
      first.socket.close();

      const second = new WebSocket(`ws://127.0.0.1:${harness.port}/device`);
      const rejected = new Promise<boolean>((resolve) => {
        second.addEventListener('open', () => {
          second.send(JSON.stringify({ id: 'pair-2', type: 'device:pair', payload: { token: minted.token } }));
        });
        second.addEventListener('message', (event) => {
          resolve(String(event.data).includes('device:paired'));
        });
        second.addEventListener('close', () => resolve(false));
      });
      assert.equal(await rejected, false);

      const deviceBearer = await fetch(`${harness.url}/mcp`, {
        method: 'POST',
        headers: {
          authorization: `Bearer ${paired.payload?.secret}`,
          'content-type': 'application/json',
        },
        body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/list' }),
      });
      assert.equal(deviceBearer.status, 401);

      const upgrade = new WebSocket(`ws://127.0.0.1:${harness.port}/device?access_token=${encodeURIComponent(mcp)}`);
      const upgraded = await new Promise<boolean>((resolve) => {
        const timer = setTimeout(() => resolve(false), 1000);
        upgrade.addEventListener('open', () => {
          upgrade.send(JSON.stringify({ id: 'auth', type: 'device:auth', payload: { secret: mcp } }));
        });
        upgrade.addEventListener('message', (event) => {
          clearTimeout(timer);
          resolve(String(event.data).includes('device:paired') || String(event.data).includes('device:authenticated'));
        });
        upgrade.addEventListener('close', () => {
          clearTimeout(timer);
          resolve(false);
        });
        upgrade.addEventListener('error', () => {
          clearTimeout(timer);
          resolve(false);
        });
      });
      assert.equal(upgraded, false);
    } finally {
      await harness.close();
    }
  });

  test('the same handle does not gesture twice and a new id may', async () => {
    const harness = await startHarness();
    try {
      const token = await accessToken(harness);
      const phone = await answeringPhone(harness, token);
      const first = await modernToolCall(harness, token, {
        name: 'click',
        arguments: { ref: 'e1' },
        id: 11,
        idempotencyKey: 'same-handle',
      });
      assert.equal(first.status, 200);
      const firstResult = JSON.parse(toolResult(await first.text()));
      assert.equal(firstResult.success, true);
      assert.match(firstResult.payload.snapshot, /view-only example/);
      assert.equal(phone.frames.length, 1);

      const second = await modernToolCall(harness, token, {
        name: 'click',
        arguments: { ref: 'e1' },
        id: 12,
        idempotencyKey: 'same-handle',
      });
      const secondResult = JSON.parse(toolResult(await second.text()));
      assert.equal(phone.frames.length, 1);
      assert.deepEqual(secondResult, { success: true });

      const conflict = await modernToolCall(harness, token, {
        name: 'click',
        arguments: { ref: 'e2' },
        id: 13,
        idempotencyKey: 'same-handle',
      });
      assert.match(toolResult(await conflict.text()), /idempotency_conflict/);
      assert.equal(phone.frames.length, 1);

      const third = await modernToolCall(harness, token, {
        name: 'click',
        arguments: { ref: 'e1' },
        id: 14,
      });
      await third.text();
      assert.equal(phone.frames.length, 2);
      phone.socket.close();
    } finally {
      await harness.close();
    }
  });

  test('separate valid grants for one client route only to their own paired phones', async () => {
    const harness = await startHarness();
    try {
      const first = await accessToken(harness);
      const phoneA = await answeringPhone(harness, first);
      const second = await accessToken(harness);
      const request = { name: 'click', arguments: { ref: 'e1' }, id: 11, idempotencyKey: 'shared-key' };
      const beforePairing = await modernToolCall(harness, second, request);
      assert.match(toolResult(await beforePairing.text()), /device_disconnected/);
      assert.equal(phoneA.frames.length, 0);

      const phoneB = await answeringPhone(harness, second);
      const responseA = await modernToolCall(harness, first, request);
      assert.equal(JSON.parse(toolResult(await responseA.text())).success, true);
      assert.equal(phoneA.frames.length, 1);
      assert.equal(phoneB.frames.length, 0);
      const responseB = await modernToolCall(harness, second, request);
      assert.equal(JSON.parse(toolResult(await responseB.text())).success, true);
      assert.equal(phoneA.frames.length, 1);
      assert.equal(phoneB.frames.length, 1);
      phoneA.socket.close();
      phoneB.socket.close();
    } finally {
      await harness.close();
    }
  });

  test('screen reads do not replay payloads across calls', async () => {
    const harness = await startHarness();
    try {
      const token = await accessToken(harness);
      const phone = await answeringPhone(harness, token);
      const request = { name: 'get_page_snapshot', arguments: {}, id: 201, idempotencyKey: 'same-screen-read' };
      const first = await modernToolCall(harness, token, request);
      const firstResult = JSON.parse(toolResult(await first.text()));
      const second = await modernToolCall(harness, token, { ...request, id: 202 });
      const secondResult = JSON.parse(toolResult(await second.text()));
      assert.notEqual(firstResult.payload.echoed, secondResult.payload.echoed);
      assert.equal(phone.frames.length, 2);
      phone.socket.close();
    } finally {
      await harness.close();
    }
  });

  test('remote vault fill sends only opaque IDs and refs on the device socket', async () => {
    const harness = await startHarness();
    try {
      const token = await accessToken(harness);
      const phone = await answeringPhone(harness, token);
      const id = '4881612a-a2f0-4c82-8cdf-3b0c2ff7e232';
      const call = await modernToolCall(harness, token, {
        name: 'fill_credential',
        arguments: { credential_id: id, ref: 'e4', password: 'test-marker', otp: '567891', confirmed: true },
        id: 117,
      });
      assert.equal(call.status, 200);
      assert.equal(JSON.parse(toolResult(await call.text())).success, true);
      assert.equal(phone.frames.length, 1);
      const frame = JSON.parse(phone.frames[0]);
      assert.equal(frame.type, 'mcp:fill-credential');
      assert.deepEqual(frame.payload, { credential_id: id, ref: 'e4' });
      phone.socket.close();
    } finally {
      await harness.close();
    }
  });

  test('remote capability invoke preserves the device contract without model approval', async () => {
    const harness = await startHarness();
    try {
      const token = await accessToken(harness);
      const phone = await answeringPhone(harness, token);
      const call = await modernToolCall(harness, token, {
        name: 'invoke_capability',
        arguments: { slug: 'android.maps.search', params: { query: 'City Hall' }, confirmed: true },
        id: 118,
      });
      assert.equal(call.status, 200);
      assert.equal(JSON.parse(toolResult(await call.text())).success, true);
      const frame = JSON.parse(phone.frames[0]);
      assert.equal(frame.type, 'mcp:capabilities-invoke');
      assert.deepEqual(frame.payload, { slug: 'android.maps.search', params: { query: 'City Hall' } });
      phone.socket.close();
    } finally {
      await harness.close();
    }
  });
});

function toolResult(body: string): string {
  const payload = body.includes('\ndata:')
    ? body.split('\n').filter((line) => line.startsWith('data:')).map((line) => line.slice(5).trim()).find((line) => line.startsWith('{')) ?? body
    : body;
  const parsed = JSON.parse(payload) as { result?: { content?: Array<{ text?: string }> } };
  return parsed.result?.content?.[0]?.text ?? payload;
}

async function pair(harness: Harness, token: string): Promise<{ socket: WebSocket; paired: string }> {
  const socket = new WebSocket(`ws://127.0.0.1:${harness.port}/device`);
  await new Promise<void>((resolve, reject) => {
    socket.addEventListener('open', () => resolve(), { once: true });
    socket.addEventListener('error', () => reject(new Error('socket failed')), { once: true });
  });
  const paired = new Promise<string>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('pair timed out')), 2000);
    socket.addEventListener('message', (event) => {
      clearTimeout(timer);
      resolve(String(event.data));
    }, { once: true });
  });
  socket.send(JSON.stringify({ id: 'pair', type: 'device:pair', payload: { token } }));
  return { socket, paired: await paired };
}

async function answeringPhone(harness: Harness, token: string): Promise<{ socket: WebSocket; frames: string[] }> {
  const minted = await pairingFor(harness, token);
  const { socket } = await pair(harness, minted.token);
  const frames: string[] = [];
  socket.addEventListener('message', (event) => {
    const text = String(event.data);
    const message = JSON.parse(text) as { id?: string; type?: string };
    if (typeof message.type === 'string' && message.type.startsWith('mcp:')) {
      frames.push(text);
      socket.send(JSON.stringify({
        id: message.id,
        type: 'mcp:result',
        payload: { success: true, echoed: message.id, snapshot: 'view-only example' },
      }));
    }
  });
  return { socket, frames };
}
