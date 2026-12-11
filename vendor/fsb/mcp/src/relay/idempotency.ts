import { createHmac, randomBytes } from 'node:crypto';
import type { DeviceResult } from './device-hub.js';

const ttlMs = 5 * 60 * 1000;
const cap = 32;

type Entry = { at: number; fingerprint: string; result: DeviceResult };
type Inflight = { fingerprint: string; call: Promise<DeviceResult> };

const stored = new Map<string, Entry>();
const inflight = new Map<string, Inflight>();
const fingerprintKey = randomBytes(32);

export type RelayCaller = {
  ownerId: string;
  invocationScope: string;
};

function prune(now = Date.now()): void {
  for (const [key, entry] of stored) {
    if (now - entry.at > ttlMs) stored.delete(key);
  }
}

export function invocationKey(caller: RelayCaller, bindingId: string, handle: string, kind = 'tool'): string {
  return fingerprintFrame([kind, caller.ownerId, caller.invocationScope, bindingId, handle]);
}

export function fingerprintFrame(value: unknown): string {
  const json = JSON.stringify(value, (_key, item) => (
    item && typeof item === 'object' && !Array.isArray(item)
      ? Object.fromEntries(Object.keys(item).sort().map((key) => [key, item[key]]))
      : item
  ));
  return createHmac('sha256', fingerprintKey).update(json).digest('base64url');
}

export function recall(key: string, now = Date.now()): Entry | undefined {
  prune(now);
  return stored.get(key);
}

export function remember(key: string, fingerprint: string, result: DeviceResult, now = Date.now()): void {
  prune(now);
  if (!stored.has(key) && stored.size >= cap) {
    const oldest = stored.keys().next().value;
    if (oldest) stored.delete(oldest);
  }
  stored.set(key, { at: now, fingerprint, result });
}

export function inflightCall(key: string): Inflight | undefined {
  return inflight.get(key);
}

export function trackInflight(key: string, fingerprint: string, call: Promise<DeviceResult>): Promise<DeviceResult> {
  inflight.set(key, { fingerprint, call });
  return call.finally(() => {
    if (inflight.get(key)?.call === call) inflight.delete(key);
  });
}
