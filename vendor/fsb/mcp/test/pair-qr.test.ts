import './bridge-test-home.js';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import WebSocket from 'ws';
import { getBridgeAuthPath, readBridgeAuthState, rotateBridgeSessionSecret, bindAllowedExtensionOrigin } from '../src/bridge-auth.js';
import { WebSocketBridge } from '../src/bridge.js';
import { consumePairingToken, issuePairingToken, renderTerminal } from '../src/phone/pair-qr.js';

const NOW = 1_700_000_000_000;
const SIXTY_DAYS_MS = 60 * 24 * 60 * 60 * 1000;
const CHROME_ORIGIN = 'chrome-extension://abcdefghijklmnopabcdefghijklmnop';

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function parsedFrame(raw: string): Record<string, unknown> | null {
  try {
    const value = JSON.parse(raw) as unknown;
    if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
    return value as Record<string, unknown>;
  } catch {
    return null;
  }
}

function collect(ws: WebSocket): string[] {
  const frames: string[] = [];
  ws.on('message', (data) => {
    frames.push(typeof data === 'string' ? data : data.toString());
  });
  return frames;
}

function onceOpen(ws: WebSocket, ms = 1500): Promise<boolean> {
  return new Promise((resolve) => {
    const timer = setTimeout(() => resolve(false), ms);
    ws.once('open', () => {
      clearTimeout(timer);
      resolve(true);
    });
    ws.once('error', () => {
      clearTimeout(timer);
      resolve(false);
    });
  });
}

function authFile(): Record<string, unknown> {
  return JSON.parse(readFileSync(getBridgeAuthPath(), 'utf8')) as Record<string, unknown>;
}

describe('pair qr', { concurrency: false }, () => {
  test('issues a 60000 millisecond token, a 60-day binding, and no console secret', async () => {
    const logs: string[] = [];
    const errors: string[] = [];
    const origLog = console.log;
    const origErr = console.error;
    console.log = (...args: unknown[]) => {
      logs.push(args.map(String).join(' '));
    };
    console.error = (...args: unknown[]) => {
      errors.push(args.map(String).join(' '));
    };
    try {
      const payload = issuePairingToken({ now: NOW, dial: 'ws://127.0.0.1:7225' });
      assert.equal(payload.v, 1);
      assert.equal(payload.purpose, 'fsb-device-pair');
      assert.equal(payload.exp, NOW + 60000);
      assert.equal(payload.dial, 'ws://127.0.0.1:7225');
      assert.equal(Object.prototype.hasOwnProperty.call(payload, 'secret'), false);
      const stored = authFile();
      const tokens = stored.pairingTokens as Array<{ token: string; exp: number }>;
      assert.equal(tokens.some((entry) => entry.token === payload.token && entry.exp === payload.exp), true);

      const qr = await renderTerminal(payload);
      assert.equal(qr.toLowerCase().includes('adb pair'), false);
      assert.equal(qr.toLowerCase().includes('wireless debugging'), false);
      const spoken = `${logs.join('\n')}\n${errors.join('\n')}`;
      assert.equal(spoken.includes(payload.token), false);

      const first = consumePairingToken({ token: payload.token, now: NOW + 1000 });
      assert.equal(first.ok, true);
      if (!first.ok) return;
      assert.equal(first.expiresAt, NOW + 1000 + SIXTY_DAYS_MS);
      const afterConsume = `${logs.join('\n')}\n${errors.join('\n')}`;
      assert.equal(afterConsume.includes(payload.token), false);
      assert.equal(afterConsume.includes(first.secret), false);
      const bound = authFile();
      const devices = bound.devices as Array<{ deviceId: string; secret: string; expiresAt: number }>;
      assert.equal(devices.some((entry) => entry.deviceId === first.deviceId && entry.secret === first.secret), true);
      const remaining = (bound.pairingTokens as Array<{ token: string }> | undefined) ?? [];
      assert.equal(remaining.some((entry) => entry.token === payload.token), false);

      const replay = consumePairingToken({ token: payload.token, now: NOW + 1000 });
      assert.equal(replay.ok, false);
      const devicesAfterReplay = authFile().devices as unknown[];
      assert.equal(devicesAfterReplay.length, devices.length);

      const late = issuePairingToken({ now: NOW, dial: 'ws://127.0.0.1:7225' });
      const atExpiry = consumePairingToken({ token: late.token, now: NOW + 60000 });
      assert.equal(atExpiry.ok, true);
      const expired = issuePairingToken({ now: NOW, dial: 'ws://127.0.0.1:7225' });
      const tooLate = consumePairingToken({ token: expired.token, now: NOW + 60001 });
      assert.equal(tooLate.ok, false);
      const unknown = consumePairingToken({ token: 'not-a-token', now: NOW });
      assert.equal(unknown.ok, false);
    } finally {
      console.log = origLog;
      console.error = origErr;
    }
  });

  test('a fake socket completes device:pair once and the secret authenticates a second socket', async () => {
    const logs: string[] = [];
    const errors: string[] = [];
    const origLog = console.log;
    const origErr = console.error;
    console.log = (...args: unknown[]) => {
      logs.push(args.map(String).join(' '));
    };
    console.error = (...args: unknown[]) => {
      errors.push(args.map(String).join(' '));
    };
    const bridge = new WebSocketBridge({ port: 0, handshakeTimeoutMs: 4_000 });
    await bridge.connect();
    const port = bridge.listeningPort();
    const issuedAt = Date.now();
    const payload = issuePairingToken({ now: issuedAt, dial: `ws://127.0.0.1:${port}` });
    const ws = new WebSocket(`ws://127.0.0.1:${port}`);
    try {
      assert.equal(await onceOpen(ws), true);
      const frames = collect(ws);
      ws.send(JSON.stringify({ type: 'device:pair', payload: { token: payload.token } }));
      const deadline = Date.now() + 1500;
      while (Date.now() < deadline) {
        const paired = frames.map(parsedFrame).filter((frame) => frame?.type === 'device:paired');
        if (paired.length > 0) break;
        await delay(20);
      }
      const pairedFrames = frames.map(parsedFrame).filter((frame) => frame?.type === 'device:paired');
      assert.equal(pairedFrames.length, 1);
      const body = pairedFrames[0]?.payload as { deviceId: string; secret: string; expiresAt: number };
      assert.equal(typeof body.deviceId, 'string');
      assert.equal(typeof body.secret, 'string');
      assert.ok(body.expiresAt >= issuedAt + SIXTY_DAYS_MS);
      assert.ok(body.expiresAt <= Date.now() + SIXTY_DAYS_MS);
      const spoken = `${logs.join('\n')}\n${errors.join('\n')}`;
      assert.equal(spoken.includes(payload.token), false);
      assert.equal(spoken.includes(body.secret), false);
      const qr = await renderTerminal(payload);
      assert.equal(qr.includes(body.secret), false);

      const again = new WebSocket(`ws://127.0.0.1:${port}`);
      assert.equal(await onceOpen(again), true);
      const againFrames = collect(again);
      again.send(JSON.stringify({ type: 'device:pair', payload: { token: payload.token } }));
      await delay(150);
      assert.equal(againFrames.map(parsedFrame).some((frame) => frame?.type === 'device:paired'), false);
      again.terminate();

      const authed = new WebSocket(`ws://127.0.0.1:${port}`, { origin: `fsb-device://${body.deviceId}` });
      assert.equal(await onceOpen(authed), true);
      const authedFrames = collect(authed);
      authed.send(JSON.stringify({ type: 'device:auth', payload: { secret: body.secret, device: 'client-supplied' } }));
      const authDeadline = Date.now() + 1500;
      while (Date.now() < authDeadline) {
        if (authedFrames.map(parsedFrame).some((frame) => frame?.type === 'agent:register')) break;
        await delay(20);
      }
      const register = authedFrames.map(parsedFrame).find((frame) => frame?.type === 'agent:register');
      assert.ok(register);
      assert.equal(register.device, body.deviceId);
      authed.terminate();
    } finally {
      ws.terminate();
      bridge.disconnect();
      console.log = origLog;
      console.error = origErr;
    }
  });

  test('pair --phone prints a terminal QR and does not reset the chrome slot', async () => {
    rotateBridgeSessionSecret();
    bindAllowedExtensionOrigin(CHROME_ORIGIN);
    const before = readBridgeAuthState();
    const preload = new URL('./bridge-test-home.ts', import.meta.url).href;
    const child = spawn(process.execPath, ['--import', 'tsx', '--import', preload, 'src/index.ts', 'pair', '--phone'], {
      cwd: dirname(dirname(fileURLToPath(import.meta.url))),
    });
    let stdout = '';
    let stderr = '';
    child.stdout.setEncoding('utf8');
    child.stderr.setEncoding('utf8');
    child.stdout.on('data', (chunk) => {
      stdout += chunk;
    });
    child.stderr.on('data', (chunk) => {
      stderr += chunk;
    });
    const code = await new Promise<number>((resolve) => {
      child.on('close', (status) => resolve(status ?? 1));
    });
    assert.equal(code, 0);
    assert.equal(stdout.toLowerCase().includes('adb pair'), false);
    assert.equal(stdout.toLowerCase().includes('wireless debugging'), false);
    assert.equal(stderr.toLowerCase().includes('adb pair'), false);
    assert.equal(stderr.toLowerCase().includes('wireless debugging'), false);
    assert.equal(readBridgeAuthState()?.allowedExtensionOrigin, before?.allowedExtensionOrigin);
    const stored = authFile();
    const tokens = stored.pairingTokens as Array<{ token: string }>;
    assert.equal(tokens.length > 0, true);
    for (const entry of tokens) {
      assert.equal(stdout.includes(entry.token), false);
      assert.equal(stderr.includes(entry.token), false);
    }
  });
});
