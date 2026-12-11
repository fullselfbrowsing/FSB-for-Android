import './bridge-test-home.js';
import assert from 'node:assert/strict';
import { chmodSync, readFileSync, writeFileSync } from 'node:fs';
import { describe, test } from 'node:test';
import WebSocket from 'ws';
import { AgentScope } from '../src/agent-scope.js';
import { getBridgeAuthPath, rememberLocalDevice, rotateBridgeSessionSecret } from '../src/bridge-auth.js';
import { WebSocketBridge } from '../src/bridge.js';
import { TaskQueue } from '../src/queue.js';
import { dispatchManualAction } from '../src/tools/manual.js';
import {
  claimAgent,
  claimedAgentIds,
  passThroughTabs,
  resetAgentClaims,
  setAgentCap,
} from '../src/phone/ownership-cap.js';

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function onceOpen(ws: WebSocket): Promise<boolean> {
  return new Promise((resolve) => {
    const timer = setTimeout(() => resolve(false), 1500);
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

describe('queue and ownership', { concurrency: false }, () => {
  test('a mutation waits while get_page_snapshot does not', async () => {
    const queue = new TaskQueue();
    let releaseMutation: () => void = () => {};
    const gate = new Promise<void>((resolve) => {
      releaseMutation = resolve;
    });
    let mutationEntered = false;
    const mutation = queue.enqueue('click', async () => {
      mutationEntered = true;
      await gate;
      return 'clicked';
    });
    const started = Date.now();
    while (!mutationEntered && Date.now() - started < 1000) await delay(10);
    assert.equal(mutationEntered, true);
    let snapshotDone = false;
    const snapshot = queue.enqueue('get_page_snapshot', async () => {
      snapshotDone = true;
      return 'snapshot';
    });
    await snapshot;
    assert.equal(snapshotDone, true);
    let mutationDone = false;
    void mutation.then(() => {
      mutationDone = true;
    });
    await delay(20);
    assert.equal(mutationDone, false);
    releaseMutation();
    assert.equal(await mutation, 'clicked');
  });

  test('a missing visual_reason or a bad client does not send', async () => {
    let sent = 0;
    const missing = await dispatchManualAction({
      tool: 'click',
      params: { client: 'Claude' },
      send: async () => {
        sent += 1;
        return { success: true };
      },
    });
    assert.equal(sent, 0);
    assert.equal(missing.errorCode, 'VISUAL_FIELDS_REQUIRED');

    const bad = await dispatchManualAction({
      tool: 'click',
      params: { visual_reason: 'show the click', client: 'Not A Client' },
      send: async () => {
        sent += 1;
        return { success: true };
      },
    });
    assert.equal(sent, 0);
    assert.equal(bad.errorCode, 'BADGE_NOT_ALLOWED');

    const allowed = await dispatchManualAction({
      tool: 'click',
      params: { visual_reason: 'show the click', client: 'Claude' },
      send: async () => {
        sent += 1;
        return { success: true };
      },
    });
    assert.equal(sent, 1);
    assert.equal(allowed.success, true);
  });

  test('the ninth claim is AGENT_CAP_REACHED and a lowered cap does not evict', () => {
    resetAgentClaims();
    setAgentCap(8);
    for (let index = 1; index <= 8; index += 1) {
      const result = claimAgent(`agent-${index}`);
      assert.equal(result.ok, true);
    }
    const ninth = claimAgent('agent-9');
    assert.equal(ninth.ok, false);
    if (ninth.ok) return;
    assert.equal(ninth.errorCode, 'AGENT_CAP_REACHED');
    assert.equal(ninth.cap, 8);
    assert.equal(ninth.active, 8);

    resetAgentClaims();
    setAgentCap(2);
    assert.equal(claimAgent('one').ok, true);
    assert.equal(claimAgent('two').ok, true);
    const third = claimAgent('three');
    assert.equal(third.ok, false);

    resetAgentClaims();
    setAgentCap(8);
    assert.equal(claimAgent('kept-a').ok, true);
    assert.equal(claimAgent('kept-b').ok, true);
    setAgentCap(1);
    assert.deepEqual(claimedAgentIds().sort(), ['kept-a', 'kept-b']);
    const afterDrop = claimAgent('kept-c');
    assert.equal(afterDrop.ok, false);
  });

  test('the ninth device register is not sent on the socket', async () => {
    resetAgentClaims();
    setAgentCap(8);
    rotateBridgeSessionSecret();
    const path = getBridgeAuthPath();
    const parsed = JSON.parse(readFileSync(path, 'utf8')) as Record<string, unknown>;
    const device = {
      deviceId: 'DeviceCap1',
      secret: 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA',
      expiresAt: Date.now() + 60 * 24 * 60 * 60 * 1000,
    };
    parsed.devices = [device];
    rememberLocalDevice(device);
    writeFileSync(path, `${JSON.stringify(parsed)}\n`, 'utf8');
    chmodSync(path, 0o600);

    const bridge = new WebSocketBridge({ port: 0, handshakeTimeoutMs: 4_000 });
    await bridge.connect();
    const ws = new WebSocket(`ws://127.0.0.1:${bridge.listeningPort()}`, {
      origin: 'fsb-device://DeviceCap1',
    });
    const frames: Array<{ type?: string }> = [];
    ws.on('message', (data) => {
      const raw = typeof data === 'string' ? data : data.toString();
      const message = JSON.parse(raw) as { id?: string; type?: string };
      frames.push(message);
      if (message.type === 'agent:register' && message.id) {
        ws.send(JSON.stringify({
          id: message.id,
          type: 'mcp:result',
          payload: { success: true, agentId: `minted-${frames.length}` },
        }));
      }
    });
    try {
      assert.equal(await onceOpen(ws), true);
      ws.send(JSON.stringify({
        type: 'device:auth',
        payload: { secret: 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA' },
      }));
      const authDeadline = Date.now() + 1500;
      while (Date.now() < authDeadline && !frames.some((frame) => frame.type === 'agent:register')) {
        await delay(20);
      }
      const baseline = frames.filter((frame) => frame.type === 'agent:register').length;
      for (let index = 0; index < 8; index += 1) {
        await new AgentScope().ensure(bridge);
      }
      const afterEight = frames.filter((frame) => frame.type === 'agent:register').length;
      assert.equal(afterEight, baseline + 8);
      await assert.rejects(() => new AgentScope().ensure(bridge));
      const afterNinth = frames.filter((frame) => frame.type === 'agent:register').length;
      assert.equal(afterNinth, afterEight);
    } finally {
      ws.terminate();
      bridge.disconnect();
    }
  });

  test('a window-handle tab shape passes through unchanged', () => {
    const tabs = [{ id: 4, title: 'Chat', isActive: true, domain: 'com.example', windowId: 9 }];
    assert.deepEqual(passThroughTabs(tabs), tabs);
  });
});
