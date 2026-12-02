import { randomBytes, randomUUID, timingSafeEqual } from 'node:crypto';

const pairTtlMs = 60_000;
const bindingTtlMs = 60 * 24 * 60 * 60 * 1000;
const openState = 1;

export type DeviceSocket = {
  send(data: string): void;
  close(code?: number, reason?: string): void;
  on(event: 'message', listener: (data: Buffer | string) => void): void;
  on(event: 'close', listener: () => void): void;
  readyState: number;
};

export type DeviceResult = {
  success: boolean;
  errorCode?: string;
  mayHaveExecuted?: boolean;
  payload?: Record<string, unknown>;
};

type PairToken = { expiresAt: number; displayName: string };
type Binding = {
  deviceId: string;
  secret: string;
  expiresAt: number;
  displayName: string;
  socket?: DeviceSocket;
};

type Waiter = {
  bindingId: string;
  wrote: boolean;
  resolve: (result: DeviceResult) => void;
};

const pairTokens = new Map<string, PairToken>();
const bindings = new Map<string, Binding>();
const secretToDevice = new Map<string, string>();
const waiters = new Map<string, Waiter>();

export function mintPairingToken(now = Date.now(), displayName = 'agent.example'): { token: string; expiresAt: number; displayName: string } {
  const token = randomBytes(32).toString('base64url');
  const expiresAt = now + pairTtlMs;
  pairTokens.set(token, { expiresAt, displayName });
  return { token, expiresAt, displayName };
}

export function consumePairingToken(token: string, now = Date.now()):
  | { ok: true; deviceId: string; secret: string; expiresAt: number }
  | { ok: false } {
  const record = pairTokens.get(token);
  pairTokens.delete(token);
  if (!record || now > record.expiresAt) return { ok: false };
  const deviceId = randomUUID();
  const secret = randomBytes(32).toString('base64url');
  const expiresAt = now + bindingTtlMs;
  bindings.set(deviceId, { deviceId, secret, expiresAt, displayName: record.displayName });
  secretToDevice.set(secret, deviceId);
  return { ok: true, deviceId, secret, expiresAt };
}

function textOf(data: Buffer | string): string {
  return typeof data === 'string' ? data : data.toString('utf8');
}

function parseFrame(raw: string): { id?: string; type?: string; payload: Record<string, unknown> } | null {
  try {
    const value = JSON.parse(raw) as unknown;
    if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
    const frame = value as Record<string, unknown>;
    const payload = frame.payload && typeof frame.payload === 'object' && !Array.isArray(frame.payload)
      ? frame.payload as Record<string, unknown>
      : {};
    return {
      id: typeof frame.id === 'string' ? frame.id : undefined,
      type: typeof frame.type === 'string' ? frame.type : undefined,
      payload,
    };
  } catch {
    return null;
  }
}

function secretsMatch(left: string, right: string): boolean {
  const a = Buffer.from(left);
  const b = Buffer.from(right);
  if (a.length !== b.length) return false;
  return timingSafeEqual(a, b);
}

function disconnect(bindingId: string): void {
  const binding = bindings.get(bindingId);
  if (binding) binding.socket = undefined;
  for (const [id, waiter] of waiters) {
    if (waiter.bindingId !== bindingId) continue;
    waiters.delete(id);
    waiter.resolve({
      success: false,
      errorCode: 'device_disconnected',
      mayHaveExecuted: waiter.wrote,
    });
  }
}

function attach(binding: Binding, socket: DeviceSocket): void {
  binding.socket = socket;
  socket.on('message', (data) => {
    const frame = parseFrame(textOf(data));
    if (!frame?.id || (frame.type !== 'mcp:result' && frame.type !== 'mcp:error')) return;
    const waiter = waiters.get(frame.id);
    if (!waiter) return;
    waiters.delete(frame.id);
    waiter.resolve({
      success: frame.type === 'mcp:result',
      payload: frame.payload,
    });
  });
  socket.on('close', () => disconnect(binding.deviceId));
}

export function bindDeviceSocket(socket: DeviceSocket, upgradeOrigin?: string): void {
  let settled = false;
  const reject = () => {
    settled = true;
    socket.close(1008, 'rejected');
  };
  socket.on('message', (data) => {
    if (settled) return;
    const frame = parseFrame(textOf(data));
    if (frame?.type === 'device:pair' && typeof frame.payload.token === 'string') {
      settled = true;
      const result = consumePairingToken(frame.payload.token);
      if (!result.ok) {
        socket.close(1008, 'rejected');
        return;
      }
      const binding = bindings.get(result.deviceId);
      if (!binding) {
        reject();
        return;
      }
      attach(binding, socket);
      socket.send(JSON.stringify({
        id: frame.id,
        type: 'device:paired',
        payload: {
          deviceId: result.deviceId,
          secret: result.secret,
          expiresAt: result.expiresAt,
        },
      }));
      return;
    }
    if (frame?.type === 'device:auth' && typeof frame.payload.secret === 'string') {
      settled = true;
      const deviceId = secretToDevice.get(frame.payload.secret);
      const binding = deviceId ? bindings.get(deviceId) : undefined;
      const claimed = typeof frame.payload.origin === 'string' ? frame.payload.origin : upgradeOrigin;
      if (!binding || claimed !== `fsb-device://${binding.deviceId}` || !secretsMatch(binding.secret, frame.payload.secret)) {
        reject();
        return;
      }
      attach(binding, socket);
      return;
    }
    reject();
  });
  socket.on('close', () => {
    settled = true;
  });
}

export function currentBindingId(now = Date.now()): string | undefined {
  for (const binding of bindings.values()) {
    if (binding.socket && binding.socket.readyState === openState && binding.expiresAt > now) {
      return binding.deviceId;
    }
  }
  return undefined;
}

export function listBindings(now = Date.now()): Array<{ deviceId: string; displayName: string; connected: boolean; expiresAt: number }> {
  return [...bindings.values()].map((binding) => ({
    deviceId: binding.deviceId,
    displayName: binding.displayName,
    connected: Boolean(binding.socket && binding.socket.readyState === openState && binding.expiresAt > now),
    expiresAt: binding.expiresAt,
  }));
}

export function revokeBinding(deviceId: string): boolean {
  const binding = bindings.get(deviceId);
  if (!binding) return false;
  binding.socket?.close(1000, 'revoked');
  secretToDevice.delete(binding.secret);
  bindings.delete(deviceId);
  disconnect(deviceId);
  return true;
}

export function livePairingQr(port: number, now = Date.now()): string | null {
  for (const [token, record] of pairTokens) {
    if (now > record.expiresAt) continue;
    return JSON.stringify({
      v: 1,
      purpose: 'fsb-device-relay',
      token,
      exp: record.expiresAt,
      dial: `ws://127.0.0.1:${port}/device`,
      name: record.displayName,
    });
  }
  return null;
}

export function notifyDevice(bindingId: string, type: string, payload: Record<string, unknown>): boolean {
  const binding = bindings.get(bindingId);
  if (!binding?.socket || binding.socket.readyState !== openState) return false;
  binding.socket.send(JSON.stringify({ id: randomUUID(), type, payload }));
  return true;
}

export function dispatchFrame(input: {
  bindingId: string;
  id: string;
  type: string;
  payload: Record<string, unknown>;
}): Promise<DeviceResult> {
  const binding = bindings.get(input.bindingId);
  if (!binding?.socket || binding.socket.readyState !== openState) {
    return Promise.resolve({ success: false, errorCode: 'device_disconnected', mayHaveExecuted: false });
  }
  return new Promise((resolve) => {
    const waiter: Waiter = { bindingId: input.bindingId, wrote: false, resolve };
    waiters.set(input.id, waiter);
    try {
      binding.socket?.send(JSON.stringify({ id: input.id, type: input.type, payload: input.payload }));
      waiter.wrote = true;
    } catch {
      waiters.delete(input.id);
      resolve({ success: false, errorCode: 'device_disconnected', mayHaveExecuted: false });
    }
  });
}
