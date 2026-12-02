import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { startHarness } from '../src/harness.ts';
import { verifier } from '../src/oauth.ts';

const packageRoot = fileURLToPath(new URL('..', import.meta.url));
const clientId = 'https://agent.example/oauth-client';
const forbiddenName = 'Totally Not That Host';

process.env.FSB_OIDC_COOKIE_KEYS = 'test-cookie-key-not-committed';

function pkce(): { verifier: string; challenge: string } {
  const value = randomBytes(32).toString('base64url');
  return {
    verifier: value,
    challenge: createHash('sha256').update(value).digest('base64url'),
  };
}

function walk(dir: string, files: string[] = []): string[] {
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === 'node_modules') continue;
    const path = join(dir, entry.name);
    if (entry.isDirectory()) walk(path, files);
    else if (entry.isFile()) files.push(path);
  }
  return files;
}

function mergeCookies(jar: Map<string, string>, response: Response): void {
  const lines = typeof response.headers.getSetCookie === 'function' ? response.headers.getSetCookie() : [];
  for (const line of lines) {
    const pair = line.split(';', 1)[0] ?? '';
    const eq = pair.indexOf('=');
    if (eq <= 0) continue;
    jar.set(pair.slice(0, eq).trim(), pair.slice(eq + 1).trim());
  }
}

function cookieHeader(jar: Map<string, string>): string {
  return [...jar.entries()].map(([key, value]) => `${key}=${value}`).join('; ');
}

async function follow(
  url: string,
  jar: Map<string, string>,
): Promise<{ status: number; url: string; body: string; location: string | null }> {
  let current = url;
  for (let hop = 0; hop < 8; hop += 1) {
    const response = await fetch(current, {
      redirect: 'manual',
      headers: { cookie: cookieHeader(jar) },
    });
    mergeCookies(jar, response);
    const location = response.headers.get('location');
    if (response.status >= 300 && response.status < 400 && location) {
      const next = new URL(location, current);
      if (next.hostname === '127.0.0.1' && next.port !== new URL(current).port && next.pathname === '/callback') {
        return { status: response.status, url: next.toString(), body: '', location: next.toString() };
      }
      current = next.toString();
      continue;
    }
    return { status: response.status, url: current, body: await response.text(), location };
  }
  throw new Error('too many redirects');
}

function authorizeUrl(base: string, resource: string, challenge: string, redirectUri: string, state: string): string {
  const url = new URL('/oauth/auth', base);
  url.searchParams.set('client_id', clientId);
  url.searchParams.set('redirect_uri', redirectUri);
  url.searchParams.set('response_type', 'code');
  url.searchParams.set('scope', 'openid');
  url.searchParams.set('code_challenge', challenge);
  url.searchParams.set('code_challenge_method', 'S256');
  url.searchParams.set('resource', resource);
  url.searchParams.set('state', state);
  return url.toString();
}

describe('oauth resource server', { concurrency: false }, () => {
  test('verifier is exported and no signing secret or jose import is committed', () => {
    assert.equal(typeof verifier, 'function');
    const pkg = JSON.parse(readFileSync(join(packageRoot, 'package.json'), 'utf8')) as {
      dependencies?: Record<string, string>;
    };
    assert.equal(pkg.dependencies?.jose, undefined);
    for (const path of walk(join(packageRoot, 'src'))) {
      if (!statSync(path).isFile()) continue;
      const text = readFileSync(path, 'utf8');
      assert.equal(text.includes('test-cookie-key-not-committed'), false, path);
      assert.equal(/keys\s*:\s*\[\s*['"][^'"]+['"]/.test(text), false, path);
      assert.equal(/from\s+['"]jose['"]/.test(text), false, path);
    }
  });

  test('a token this provider did not issue is 401', async () => {
    const harness = await startHarness();
    try {
      const response = await fetch(`${harness.url}/mcp`, {
        headers: { authorization: 'Bearer eyJhbGciOiJub25lIn0.not-issued-here' },
      });
      assert.equal(response.status, 401);
      const challenge = response.headers.get('www-authenticate') ?? '';
      assert.match(challenge, /invalid_token/);
      assert.match(challenge, /oauth-protected-resource/);
      const body = await response.text();
      assert.equal(body.includes('<html'), false);
    } finally {
      await harness.close();
    }
  });

  test('a session cookie without a bearer is 401', async () => {
    const harness = await startHarness();
    try {
      const response = await fetch(`${harness.url}/mcp`, {
        headers: { cookie: '_session=abc; _interaction=abc; _interaction_resume=abc' },
      });
      assert.equal(response.status, 401);
      assert.match(response.headers.get('www-authenticate') ?? '', /invalid_token/);
    } finally {
      await harness.close();
    }
  });

  test('a device secret and a hash key are not MCP access tokens', async () => {
    const harness = await startHarness();
    try {
      for (const token of [`fsb-device.${'a'.repeat(43)}`, 'b'.repeat(64)]) {
        const response = await fetch(`${harness.url}/mcp`, {
          headers: { authorization: `Bearer ${token}` },
        });
        assert.equal(response.status, 401, token.slice(0, 12));
      }
    } finally {
      await harness.close();
    }
  });

  test('client_credentials is rejected and discovery advertises only S256', async () => {
    const harness = await startHarness();
    try {
      const rejected = await fetch(`${harness.url}/oauth/token`, {
        method: 'POST',
        headers: { 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({
          grant_type: 'client_credentials',
          client_id: clientId,
        }),
      });
      assert.notEqual(rejected.status, 200);
      const body = (await rejected.json()) as { error?: string; access_token?: string };
      assert.equal(body.access_token, undefined);
      assert.equal(body.error, 'unsupported_grant_type');

      const discovery = await fetch(`${harness.url}/oauth/.well-known/openid-configuration`);
      assert.equal(discovery.status, 200);
      const doc = (await discovery.json()) as { code_challenge_methods_supported?: string[] };
      assert.deepEqual(doc.code_challenge_methods_supported, ['S256']);
      assert.equal(doc.code_challenge_methods_supported.includes('plain'), false);
    } finally {
      await harness.close();
    }
  });

  test('consent renders on every authorization, including after a grant exists', async () => {
    const harness = await startHarness();
    try {
      const resource = `${harness.url}/mcp`;
      const redirectUri = `http://127.0.0.1:${20000 + Math.floor(Math.random() * 20000)}/callback`;
      const first = pkce();
      const jar = new Map<string, string>();
      const consent = await follow(
        authorizeUrl(harness.url, resource, first.challenge, redirectUri, 'state-1'),
        jar,
      );
      assert.equal(consent.status, 200);
      assert.match(consent.body, /ff6b35/);
      assert.equal(consent.body.includes('fonts.googleapis.com'), false);
      assert.match(consent.body, /agent\.example/);
      assert.equal(consent.body.includes(forbiddenName), false);
      const action = consent.body.match(/action="([^"]+)"/)?.[1];
      assert.ok(action, 'consent form action');

      const confirm = await fetch(new URL(action, consent.url), {
        method: 'POST',
        redirect: 'manual',
        headers: { cookie: cookieHeader(jar), 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ confirm: 'yes' }),
      });
      mergeCookies(jar, confirm);
      assert.ok(jar.size > 0, 'interaction cookies');
      const confirmed = await follow(new URL(confirm.headers.get('location') ?? '', consent.url).toString(), jar);
      const redirected = confirmed.location ?? confirmed.url;
      const code = new URL(redirected).searchParams.get('code');
      assert.ok(code, 'authorization code');

      const exchanged = await fetch(`${harness.url}/oauth/token`, {
        method: 'POST',
        headers: { 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({
          grant_type: 'authorization_code',
          code,
          redirect_uri: redirectUri,
          client_id: clientId,
          code_verifier: first.verifier,
          resource,
        }),
      });
      assert.equal(exchanged.status, 200);
      const token = (await exchanged.json()) as { access_token?: string };
      assert.equal(typeof token.access_token, 'string');
      const accepted = await fetch(`${harness.url}/mcp`, {
        headers: { authorization: `Bearer ${token.access_token}` },
      });
      assert.notEqual(accepted.status, 401);

      const second = pkce();
      const again = await follow(
        authorizeUrl(harness.url, resource, second.challenge, redirectUri, 'state-2'),
        jar,
      );
      assert.equal(again.status, 200);
      assert.match(again.body, /ff6b35/);
      assert.equal(again.body.includes('fonts.googleapis.com'), false);
      assert.equal(again.url.includes('code='), false);
    } finally {
      await harness.close();
    }
  });

  test('protected-resource metadata names this server /mcp URL', async () => {
    const harness = await startHarness();
    try {
      const expected = `${harness.url}/mcp`;
      for (const path of ['/.well-known/oauth-protected-resource', '/.well-known/oauth-protected-resource/mcp']) {
        const response = await fetch(`${harness.url}${path}`, { headers: { host: 'evil.example' } });
        assert.equal(response.status, 200);
        assert.match(response.headers.get('content-type') ?? '', /application\/json/);
        const body = (await response.json()) as { resource?: string; authorization_servers?: string[] };
        assert.equal(body.resource, expected);
        assert.equal(body.resource?.endsWith('/'), false);
        assert.equal(body.authorization_servers?.[0], `${harness.url}/oauth`);
        assert.equal(JSON.stringify(body).includes('evil.example'), false);
      }
      for (const path of ['/.well-known/oauth-authorization-server', '/.well-known/oauth-authorization-server/oauth']) {
        const response = await fetch(`${harness.url}${path}`);
        const text = await response.text();
        assert.equal(response.status, 200, path);
        assert.equal(/<html|cannot get /i.test(text), false, path);
        const doc = JSON.parse(text) as { issuer?: string };
        assert.equal(doc.issuer, `${harness.url}/oauth`);
      }
    } finally {
      await harness.close();
    }
  });
});
