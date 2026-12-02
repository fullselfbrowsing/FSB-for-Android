import assert from 'node:assert/strict';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { startHarness } from '../src/harness.ts';

const packageRoot = dirname(fileURLToPath(new URL('..', import.meta.url)));

function listData(): string[] | null {
  if (!existsSync('/data')) return null;
  return readdirSync('/data').sort();
}

async function readResponse(url: string, init?: RequestInit): Promise<{
  status: number;
  body: string;
  contentType: string;
}> {
  const response = await fetch(url, init);
  return {
    status: response.status,
    body: await response.text(),
    contentType: response.headers.get('content-type') ?? '',
  };
}

function isHtml404(body: string, contentType: string): boolean {
  if (/cannot get /i.test(body)) return true;
  if (contentType.includes('text/html') && /<html|<!doctype/i.test(body)) return true;
  return false;
}

function looksLikePhoneRelay(body: string): boolean {
  return /device:paired|phoneRelay|data-surface="phone"/i.test(body);
}

function deviceSocketAccepted(url: string): Promise<boolean> {
  return new Promise((resolve) => {
    let settled = false;
    const finish = (accepted: boolean) => {
      if (settled) return;
      settled = true;
      resolve(accepted);
    };
    const ws = new WebSocket(url);
    const timer = setTimeout(() => {
      try {
        ws.close();
      } catch {
        // The upgrade was already rejected.
      }
      finish(false);
    }, 800);
    ws.addEventListener('open', () => {
      clearTimeout(timer);
      try {
        ws.close();
      } catch {
        // Already closing.
      }
      finish(true);
    });
    ws.addEventListener('error', () => {
      clearTimeout(timer);
      finish(false);
    });
    ws.addEventListener('close', () => {
      clearTimeout(timer);
      finish(false);
    });
  });
}

describe('fsb-server mount', { concurrency: false }, () => {
  test('the package has no fly deploy script and the directory has no fly.toml', () => {
    const pkg = JSON.parse(readFileSync(join(packageRoot, 'package.json'), 'utf8')) as {
      private?: boolean;
      scripts?: Record<string, string>;
    };
    assert.equal(pkg.private, true);
    const scripts = JSON.stringify(pkg.scripts ?? {});
    assert.equal(/\bfly\s+deploy\b|\bfly\s+apps\s+create\b|\bfly\s+launch\b/.test(scripts), false);
    assert.equal(existsSync(join(packageRoot, 'fly.toml')), false);
  });

  test('MOUNT.md names fsb-server and the forbidden paths', () => {
    const mount = readFileSync(join(packageRoot, 'MOUNT.md'), 'utf8');
    assert.match(mount, /fsb-server/);
    assert.match(mount, /3847/);
    assert.match(mount, /\/mcp/);
    assert.match(mount, /\/device/);
    assert.match(mount, /\/ws/);
    assert.match(mount, /\/api\/pair/);
    assert.match(mount, /\/dashboard/);
    assert.match(mount, /does not fly deploy/i);
    assert.match(mount, /no second fly\.toml app name/i);
    assert.match(mount, /express\.static/);
    assert.match(mount, /HTML 404/);
  });

  test('GET /mcp without a bearer is not the HTML 404', async () => {
    const before = listData();
    const harness = await startHarness();
    try {
      assert.equal(harness.address, '127.0.0.1');
      const res = await readResponse(`${harness.url}/mcp`);
      assert.equal(isHtml404(res.body, res.contentType), false);
      assert.equal(res.contentType.includes('text/html'), false);
      assert.doesNotMatch(res.body, /<html|<!doctype|cannot get /i);
      JSON.parse(res.body);
      assert.equal(listData()?.join('\n') ?? null, before?.join('\n') ?? null);
    } finally {
      await harness.close();
    }
  });

  test('GET /ws is not the phone socket', async () => {
    const harness = await startHarness();
    try {
      const accepted = await deviceSocketAccepted(`ws://127.0.0.1:${harness.port}/ws`);
      assert.equal(accepted, false);
      const res = await readResponse(`${harness.url}/ws`);
      assert.equal(looksLikePhoneRelay(res.body), false);
    } finally {
      await harness.close();
    }
  });

  test('GET /api/pair and GET /dashboard are not the phone relay', async () => {
    const harness = await startHarness();
    try {
      for (const path of ['/api/pair', '/dashboard']) {
        const res = await readResponse(`${harness.url}${path}`);
        assert.equal(looksLikePhoneRelay(res.body), false);
        assert.equal(res.body.includes('data-surface="phone"'), false);
        const accepted = await deviceSocketAccepted(`ws://127.0.0.1:${harness.port}${path}`);
        assert.equal(accepted, false);
      }
    } finally {
      await harness.close();
    }
  });

  test('the log sink records method path status and duration, not the body', async () => {
    const before = listData();
    const harness = await startHarness();
    try {
      await readResponse(`${harness.url}/mcp?token=secret-marker`, {
        method: 'POST',
        headers: { 'content-type': 'text/plain' },
        body: 'secret-marker ffd8',
      });
      const joined = harness.logs.join('\n');
      assert.match(joined, /POST \/mcp (401|404) \d+/);
      assert.equal(joined.includes('secret-marker'), false);
      assert.equal(joined.includes('ffd8'), false);
      assert.equal(listData()?.join('\n') ?? null, before?.join('\n') ?? null);
    } finally {
      await harness.close();
    }
  });
});
