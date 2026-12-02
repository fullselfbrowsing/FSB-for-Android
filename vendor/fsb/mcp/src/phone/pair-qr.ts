import { createRequire } from 'node:module';
import { randomBytes } from 'node:crypto';
import {
  type BridgeAuthState,
  type DeviceRecord,
  type PairingTokenRecord,
  forgetLocalToken,
  readBridgeAuthState,
  rememberLocalDevice,
  rememberLocalToken,
  rotateBridgeSessionSecret,
  saveBridgeAuthState,
} from '../bridge-auth.js';
import { mintDeviceId, mintDeviceSecret } from './device-session.js';

const require = createRequire(import.meta.url);
const QRCode = require('qrcode') as {
  toString: (text: string, options: { type: 'terminal' }) => Promise<string>;
};

const SIXTY_DAYS_MS = 60 * 24 * 60 * 60 * 1000;
const TOKEN_TTL_MS = 60_000;

export interface PairingPayload {
  v: 1;
  purpose: 'fsb-device-pair';
  token: string;
  exp: number;
  dial: string;
}

export type ConsumeResult =
  | { ok: true; deviceId: string; secret: string; expiresAt: number }
  | { ok: false };

let memoryTokens: PairingTokenRecord[] = [];

function currentState(): BridgeAuthState {
  return readBridgeAuthState() ?? rotateBridgeSessionSecret();
}

function persist(tokens: PairingTokenRecord[], devices?: DeviceRecord[]): BridgeAuthState {
  memoryTokens = tokens;
  const existing = currentState();
  const next: BridgeAuthState = {
    ...existing,
    pairingTokens: tokens,
    ...(devices ? { devices } : {}),
  };
  saveBridgeAuthState(next);
  return next;
}

function loadTokens(): PairingTokenRecord[] {
  const stored = readBridgeAuthState()?.pairingTokens;
  if (!stored || stored.length === 0) {
    return memoryTokens.map((entry) => ({ ...entry }));
  }
  memoryTokens = stored;
  return stored.map((entry) => ({ ...entry }));
}

export function issuePairingToken(input: { now: number; dial: string }): PairingPayload {
  const token = randomBytes(32).toString('base64url');
  const payload: PairingPayload = {
    v: 1,
    purpose: 'fsb-device-pair',
    token,
    exp: input.now + TOKEN_TTL_MS,
    dial: input.dial,
  };
  const tokens = loadTokens();
  const record = { token, exp: payload.exp, dial: payload.dial };
  tokens.push(record);
  rememberLocalToken(record);
  persist(tokens);
  return payload;
}

export function consumePairingToken(input: { token: string; now: number }): ConsumeResult {
  const tokens = loadTokens();
  const index = tokens.findIndex((entry) => entry.token === input.token);
  if (index === -1) return { ok: false };
  const entry = tokens[index];
  tokens.splice(index, 1);
  forgetLocalToken(entry.token);
  if (input.now > entry.exp) {
    persist(tokens);
    return { ok: false };
  }
  const deviceId = mintDeviceId();
  const secret = mintDeviceSecret();
  const expiresAt = input.now + SIXTY_DAYS_MS;
  const existing = currentState();
  const binding = { deviceId, secret, expiresAt };
  rememberLocalDevice(binding);
  const devices = [...(existing.devices ?? []), binding];
  persist(tokens, devices);
  return { ok: true, deviceId, secret, expiresAt };
}

export async function renderTerminal(payload: PairingPayload): Promise<string> {
  return QRCode.toString(JSON.stringify(payload), { type: 'terminal' });
}
