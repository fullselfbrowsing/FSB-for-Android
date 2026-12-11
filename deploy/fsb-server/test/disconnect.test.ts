import assert from 'node:assert/strict';
import { mkdtempSync, readdirSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, test } from 'node:test';
import Ws from 'ws';
import { startHarness, type Harness } from '../src/harness.ts';
import { accessToken, modernToolCall, pairingFor } from './mcp-client.ts';

process.env.FSB_OIDC_COOKIE_KEYS = 'test-cookie-key-not-committed';

function listDir(path: string): string[] | null {
  if (!existsSync(path)) return null;
  return readdirSync(path).sort();
}

describe('device disconnect', { concurrency: false }, () => {
  test('socket close returns device_disconnected within 5 seconds and does not log the snapshot', async () => {
    const dataDir = mkdtempSync(join(tmpdir(), 'fsb-data-'));
    process.env.FSB_DATA_DIR = dataDir;
    const before = listDir('/data');
    const harness = await startHarness();
    const lines: string[] = [];
    const original = console.log;
    console.log = (...args: unknown[]) => {
      lines.push(args.map(String).join(' '));
    };
    try {
      const token = await accessToken(harness);
      const phone = await pairPhone(harness, token);
      const pending = modernToolCall(harness, token, {
        name: 'click',
        arguments: { ref: 'e1', note: 'secret-marker', image: 'ffd8' },
        id: 7,
      });
      await Promise.race([
        phone.received,
        new Promise<void>((_, reject) => {
          setTimeout(() => reject(new Error('phone did not receive a gesture frame')), 2000);
        }),
      ]);
      const closedAt = Date.now();
      phone.socket.close();
      const response = await Promise.race([
        pending,
        new Promise<Response>((_, reject) => {
          setTimeout(() => reject(new Error('device_disconnected was not returned within 5 seconds')), 5000);
        }),
      ]);
      assert.ok(Date.now() - closedAt < 5000);
      const text = await response.text();
      assert.match(text, /device_disconnected/);
      assert.match(text, /mayHaveExecuted/);
      const sink = `${harness.logs.join('\n')}\n${lines.join('\n')}`;
      assert.equal(sink.includes('secret-marker'), false);
      assert.equal(sink.includes('ffd8'), false);
      assert.deepEqual(listDir('/data'), before);
      assert.deepEqual(listDir(dataDir), []);
    } finally {
      console.log = original;
      delete process.env.FSB_DATA_DIR;
      await harness.close();
    }
  });
});

test('a replacement socket authenticates with the phone Origin and survives prior socket closure', async () => {
  const harness = await startHarness();
  try {
    const token = await accessToken(harness);
    const minted = await pairingFor(harness, token);
    const first = new WebSocket(`ws://127.0.0.1:${harness.port}/device`);
    await new Promise<void>((resolve, reject) => {
      first.addEventListener('open', () => resolve(), { once: true });
      first.addEventListener('error', () => reject(new Error('pair socket failed')), { once: true });
    });
    const paired = new Promise<string>((resolve) => {
      first.addEventListener('message', (event) => resolve(String(event.data)), { once: true });
    });
    first.send(JSON.stringify({ id: 'pair', type: 'device:pair', payload: { token: minted.token } }));
    const payload = JSON.parse(await paired).payload as { deviceId: string; secret: string };
    const replaced = new Promise<number>((resolve) => {
      first.addEventListener('close', (event) => resolve(event.code), { once: true });
    });
    const origin = `fsb-device://${payload.deviceId}`;
    const second = new Ws(`ws://127.0.0.1:${harness.port}/device`, { headers: { origin } });
    const closed = new Promise<number>((resolve) => {
      second.addEventListener('close', (event) => resolve(event.code), { once: true });
    });
    await new Promise<void>((resolve, reject) => {
      second.addEventListener('open', () => resolve(), { once: true });
      second.addEventListener('error', () => reject(new Error('auth socket failed')), { once: true });
    });
    second.send(JSON.stringify({ id: 'auth', type: 'device:auth', payload: { secret: payload.secret } }));
    assert.equal(await replaced, 1000);
    assert.notEqual(second.readyState, Ws.CLOSED);
    second.on('message', (event) => {
      const frame = JSON.parse(event.toString());
      second.send(JSON.stringify({ id: frame.id, type: 'mcp:result', payload: { success: true, replacement: true } }));
    });
    const response = await modernToolCall(harness, token, { name: 'get_page_snapshot', arguments: {}, id: 14 });
    assert.match(await response.text(), /replacement/);
    second.close();
    assert.notEqual(await closed, 1008);
  } finally {
    await harness.close();
  }
});

async function pairPhone(harness: Harness, token: string): Promise<{ socket: WebSocket; received: Promise<void> }> {
  const minted = await pairingFor(harness, token);
  const socket = new WebSocket(`ws://127.0.0.1:${harness.port}/device`);
  await new Promise<void>((resolve, reject) => {
    socket.addEventListener('open', () => resolve(), { once: true });
    socket.addEventListener('error', () => reject(new Error('device socket failed')), { once: true });
  });
  let resolveReceived: () => void = () => {};
  const received = new Promise<void>((resolve) => {
    resolveReceived = resolve;
  });
  socket.addEventListener('message', (event) => {
    const text = String(event.data);
    if (text.includes('mcp:')) resolveReceived();
  });
  socket.send(JSON.stringify({ id: 'pair-1', type: 'device:pair', payload: { token: minted.token } }));
  const paired = await new Promise<string>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('pair timed out')), 2000);
    socket.addEventListener('message', (event) => {
      clearTimeout(timer);
      resolve(String(event.data));
    }, { once: true });
  });
  assert.match(paired, /device:paired/);
  return { socket, received };
}
