import { createHash, randomBytes } from 'node:crypto';
import assert from 'node:assert/strict';
import type { Harness } from '../src/harness.ts';
import { verifier } from '../src/oauth.ts';
import { clientDisplayName } from '../src/consent.ts';
import { livePairingQr, mintPairingToken } from '../../../vendor/fsb/mcp/src/relay/device-hub.ts';

const clientId = 'https://agent.example/oauth-client';

export async function pairingFor(harness: Harness, token: string, mint = true): Promise<{
  dial: string;
  token: string;
  exp: number;
  name: string;
  purpose: string;
}> {
  const access = await verifier(token);
  assert.equal(access.resource.href, `${harness.url}/mcp`);
  const ownerId = access.extra.relayOwnerId;
  if (mint) mintPairingToken(ownerId, clientDisplayName(access.clientId));
  const pairing = livePairingQr(ownerId, `ws://127.0.0.1:${harness.port}/device`);
  assert.ok(pairing);
  return JSON.parse(pairing);
}

function pkce(): { verifier: string; challenge: string } {
  const value = randomBytes(32).toString('base64url');
  return { verifier: value, challenge: createHash('sha256').update(value).digest('base64url') };
}

function mergeCookies(jar: Map<string, string>, response: Response): void {
  for (const line of response.headers.getSetCookie?.() ?? []) {
    const pair = line.split(';', 1)[0] ?? '';
    const eq = pair.indexOf('=');
    if (eq > 0) jar.set(pair.slice(0, eq).trim(), pair.slice(eq + 1).trim());
  }
}

function cookieHeader(jar: Map<string, string>): string {
  return [...jar.entries()].map(([key, value]) => `${key}=${value}`).join('; ');
}

async function follow(url: string, jar: Map<string, string>): Promise<{ url: string; body: string; location: string | null }> {
  let current = url;
  for (let hop = 0; hop < 8; hop += 1) {
    const response = await fetch(current, { redirect: 'manual', headers: { cookie: cookieHeader(jar) } });
    mergeCookies(jar, response);
    const location = response.headers.get('location');
    if (response.status >= 300 && response.status < 400 && location) {
      const next = new URL(location, current);
      if (next.pathname === '/callback' && next.port !== new URL(current).port) {
        return { url: next.toString(), body: '', location: next.toString() };
      }
      current = next.toString();
      continue;
    }
    return { url: current, body: await response.text(), location };
  }
  throw new Error('too many redirects');
}

export async function accessToken(harness: Harness): Promise<string> {
  const resource = `${harness.url}/mcp`;
  const redirectUri = `http://127.0.0.1:${22000 + Math.floor(Math.random() * 10000)}/callback`;
  const proof = pkce();
  const jar = new Map<string, string>();
  const authorize = new URL('/oauth/auth', harness.url);
  authorize.searchParams.set('client_id', clientId);
  authorize.searchParams.set('redirect_uri', redirectUri);
  authorize.searchParams.set('response_type', 'code');
  authorize.searchParams.set('scope', 'openid');
  authorize.searchParams.set('code_challenge', proof.challenge);
  authorize.searchParams.set('code_challenge_method', 'S256');
  authorize.searchParams.set('resource', resource);
  authorize.searchParams.set('state', 'relay');
  const consent = await follow(authorize.toString(), jar);
  const action = consent.body.match(/action="([^"]+)"/)?.[1];
  assert.ok(action);
  const confirm = await fetch(new URL(action, consent.url), {
    method: 'POST',
    redirect: 'manual',
    headers: { cookie: cookieHeader(jar), 'content-type': 'application/x-www-form-urlencoded' },
    body: 'confirm=yes',
  });
  mergeCookies(jar, confirm);
  const confirmed = await follow(new URL(confirm.headers.get('location') ?? '', consent.url).toString(), jar);
  const code = new URL(confirmed.location ?? confirmed.url).searchParams.get('code');
  assert.ok(code);
  const exchanged = await fetch(`${harness.url}/oauth/token`, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'authorization_code',
      code,
      redirect_uri: redirectUri,
      client_id: clientId,
      code_verifier: proof.verifier,
      resource,
    }),
  });
  const token = (await exchanged.json()) as { access_token?: string };
  assert.equal(typeof token.access_token, 'string');
  return token.access_token!;
}

export async function modernToolCall(
  harness: Harness,
  token: string,
  input: { name: string; arguments: Record<string, unknown>; id: number; idempotencyKey?: string },
): Promise<Response> {
  const headers: Record<string, string> = {
    authorization: `Bearer ${token}`,
    'content-type': 'application/json',
    accept: 'application/json, text/event-stream',
    'mcp-protocol-version': '2026-07-28',
    'mcp-method': 'tools/call',
    'mcp-name': input.name,
  };
  if (input.idempotencyKey) headers['idempotency-key'] = input.idempotencyKey;
  return fetch(`${harness.url}/mcp`, {
    method: 'POST',
    headers,
    body: JSON.stringify({
      jsonrpc: '2.0',
      id: input.id,
      method: 'tools/call',
      params: {
        name: input.name,
        arguments: input.arguments,
        _meta: {
          'io.modelcontextprotocol/protocolVersion': '2026-07-28',
          'io.modelcontextprotocol/clientCapabilities': {},
          'io.modelcontextprotocol/clientInfo': { name: 'relay', version: '0' },
        },
      },
    }),
  });
}
