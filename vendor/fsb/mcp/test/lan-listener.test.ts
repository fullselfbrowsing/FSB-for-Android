import './bridge-test-home.js';
import assert from 'node:assert/strict';
import { chmodSync, readFileSync, writeFileSync } from 'node:fs';
import { describe, test } from 'node:test';
import WebSocket from 'ws';
import { getBridgeAuthPath, rotateBridgeSessionSecret } from '../src/bridge-auth.js';
import { WebSocketBridge } from '../src/bridge.js';
import { LanListener } from '../src/lan-listener.js';

const OTHER_DEVICE_ID = 'OtherDev1';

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

function onceClose(ws: WebSocket, ms = 1500): Promise<string> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('close timed out')), ms);
    ws.once('close', (_code, reason) => {
      clearTimeout(timer);
      resolve(Buffer.isBuffer(reason) ? reason.toString('utf8') : String(reason ?? ''));
    });
  });
}

describe('lan listener', { concurrency: false }, () => {
  test('listener is not the hub and a non-loopback hub bind still throws', () => {
    assert.notEqual(LanListener, WebSocketBridge);
    assert.throws(
      () => new WebSocketBridge({ host: '0.0.0.0' }),
      (error: unknown) => {
        assert.equal((error as { code?: string }).code, 'BRIDGE_NON_LOOPBACK_BIND');
        return true;
      },
    );
    assert.doesNotThrow(() => new LanListener({ host: '0.0.0.0', port: 9 }));
  });

  test('attachAuthenticatedDevice throws unless the identity is already authenticated', async () => {
    const hub = new WebSocketBridge({ port: 0 });
    await hub.connect();
    try {
      assert.throws(
        () => hub.attachAuthenticatedDevice({} as WebSocket, {
          authenticated: false,
          deviceId: OTHER_DEVICE_ID,
        }),
        /authenticated/,
      );
    } finally {
      hub.disconnect();
    }
  });

  test('a checked token is injected and a wrong token learns no other device id', async () => {
    const { issuePairingToken } = await import('../src/phone/pair-qr.js');
    rotateBridgeSessionSecret();
    const path = getBridgeAuthPath();
    const parsed = JSON.parse(readFileSync(path, 'utf8')) as Record<string, unknown>;
    parsed.devices = [{
      deviceId: OTHER_DEVICE_ID,
      secret: 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA',
      expiresAt: Date.now() + 60 * 24 * 60 * 60 * 1000,
    }];
    writeFileSync(path, `${JSON.stringify(parsed)}\n`, 'utf8');
    chmodSync(path, 0o600);

    const now = Date.now();
    const payload = issuePairingToken({ now, dial: 'ws://127.0.0.1:9' });
    const hub = new WebSocketBridge({ port: 0, handshakeTimeoutMs: 4_000 });
    await hub.connect();
    const listener = new LanListener({ hub });
    await listener.start({ host: '127.0.0.1', port: 0 });
    const url = `ws://127.0.0.1:${listener.listeningPort()}`;
    const good = new WebSocket(url);
    let bad: WebSocket | null = null;
    try {
      assert.equal(await onceOpen(good), true);
      const goodFrames = collect(good);
      good.send(JSON.stringify({ type: 'device:pair', payload: { token: payload.token, now } }));
      const deadline = Date.now() + 1500;
      while (Date.now() < deadline) {
        if (goodFrames.map(parsedFrame).some((frame) => frame?.type === 'agent:register')) break;
        await delay(20);
      }
      const register = goodFrames.map(parsedFrame).find((frame) => frame?.type === 'agent:register');
      assert.ok(register);
      assert.equal(typeof register.device, 'string');
      assert.notEqual(register.device, OTHER_DEVICE_ID);
      assert.equal(goodFrames.some((frame) => frame.includes(OTHER_DEVICE_ID)), false);

      bad = new WebSocket(url);
      assert.equal(await onceOpen(bad), true);
      const badFrames = collect(bad);
      const closed = onceClose(bad);
      bad.send(JSON.stringify({ type: 'device:pair', payload: { token: 'wrong-token', now } }));
      const reason = await closed;
      assert.equal(badFrames.map(parsedFrame).some((frame) => String(frame?.type ?? '').startsWith('mcp:')), false);
      assert.equal(badFrames.some((frame) => frame.includes(OTHER_DEVICE_ID)), false);
      assert.equal(reason.includes(OTHER_DEVICE_ID), false);
      assert.equal(badFrames.map(parsedFrame).some((frame) => frame?.type === 'agent:register'), false);
    } finally {
      good.terminate();
      bad?.terminate();
      await listener.close();
      hub.disconnect();
    }
  });
});
