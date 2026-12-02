import assert from 'node:assert/strict';
import { mkdtempSync, readdirSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, test } from 'node:test';
import { startHarness, type Harness } from '../src/harness.ts';
import { mintPairingToken } from '../../../vendor/fsb/mcp/src/relay/device-hub.ts';
import { accessToken, modernToolCall } from './mcp-client.ts';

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
      const phone = await pairPhone(harness);
      const token = await accessToken(harness);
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

async function pairPhone(harness: Harness): Promise<{ socket: WebSocket; received: Promise<void> }> {
  const minted = mintPairingToken();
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
