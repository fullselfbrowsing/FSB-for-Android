import type { DeviceResult } from './device-hub.ts';

const ttlMs = 5 * 60 * 1000;
const cap = 32;

type Entry = { at: number; result: DeviceResult };

const stored = new Map<string, Entry>();
const inflight = new Map<string, Promise<DeviceResult>>();

function prune(now = Date.now()): void {
  for (const [key, entry] of stored) {
    if (now - entry.at > ttlMs) stored.delete(key);
  }
}

export function invocationKey(bindingId: string, handle: string): string {
  return `${bindingId}:${handle}`;
}

export function recall(key: string, now = Date.now()): DeviceResult | undefined {
  prune(now);
  return stored.get(key)?.result;
}

export function remember(key: string, result: DeviceResult, now = Date.now()): void {
  prune(now);
  if (!stored.has(key) && stored.size >= cap) {
    const oldest = stored.keys().next().value;
    if (oldest) stored.delete(oldest);
  }
  stored.set(key, { at: now, result });
}

export function inflightCall(key: string): Promise<DeviceResult> | undefined {
  return inflight.get(key);
}

export function trackInflight(key: string, call: Promise<DeviceResult>): Promise<DeviceResult> {
  inflight.set(key, call);
  return call.finally(() => {
    if (inflight.get(key) === call) inflight.delete(key);
  });
}
