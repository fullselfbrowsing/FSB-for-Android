import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { existsSync, mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { start } from '../page/serve.mjs';

const repoRoot = join(dirname(fileURLToPath(import.meta.url)), '..', '..');

function walk(nodes, out = []) {
  for (const node of nodes || []) {
    out.push(node);
    walk(node.children, out);
  }
  return out;
}

test('import boundary and loopback tap route', async () => {
  const spikeRoot = mkdtempSync(join(tmpdir(), 'spike-boundary-'));
  const badRoot = mkdtempSync(join(tmpdir(), 'spike-bad-import-'));
  const cleanRoot = mkdtempSync(join(tmpdir(), 'spike-clean-import-'));
  let server;
  process.env.SPIKE_ROOT = spikeRoot;
  try {
    const harness = spawnSync(process.execPath, ['spike/run.mjs'], {
      cwd: repoRoot,
      env: { ...process.env, SPIKE_ROOT: spikeRoot, SPIKE_SKIP_ADB: '1' },
      encoding: 'utf8',
    });
    assert.equal(harness.status, 0, `${harness.stderr || ''}\n${harness.stdout || ''}`);

    mkdirSync(join(badRoot, 'android'), { recursive: true });
    writeFileSync(join(badRoot, 'android', 'Fake.kt'), 'val source = "spike/harness.mjs"\n');
    const bad = spawnSync(process.execPath, ['spike/check.mjs', '--root', badRoot], {
      cwd: repoRoot,
      encoding: 'utf8',
    });
    assert.equal(bad.status, 1, bad.stderr);

    const clean = spawnSync(process.execPath, ['spike/check.mjs', '--root', cleanRoot], {
      cwd: repoRoot,
      encoding: 'utf8',
    });
    assert.equal(clean.status, 0, clean.stderr);

    server = await start({ port: 0, spikeRoot });
    const address = server.address();
    assert.equal(address.address, '127.0.0.1');
    const base = `http://127.0.0.1:${address.port}`;
    const page = await fetch(`${base}/`);
    const html = await page.text();
    assert.equal(
      html.includes("fetch('/snapshot.json')") || html.includes('fetch("/snapshot.json")'),
      true,
    );
    assert.equal(html.includes('com.example.views:id/send'), false);

    const snapshotResponse = await fetch(`${base}/snapshot.json`);
    const snapshot = await snapshotResponse.json();
    const send = walk(snapshot.nodes).find((node) => node.resourceId === 'com.example.views:id/send');
    assert.ok(send);
    const tapLog = join(spikeRoot, 'out', 'taps.jsonl');
    const before = existsSync(tapLog) ? readFileSync(tapLog, 'utf8') : '';
    const tap = await fetch(`${base}/tap`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        ref: send.eN,
        hash: send.primaryHash,
        fixtureId: snapshot.fixtureId,
        kind: 'recorded-fixture-tap',
      }),
    });
    assert.equal(tap.status, 204);
    const after = readFileSync(tapLog, 'utf8');
    assert.notEqual(after, before);
    assert.equal(after.includes(send.eN), true);
    assert.equal(after.includes(send.primaryHash), true);
    assert.equal(after.includes(snapshot.fixtureId), true);
    assert.equal(after.includes('recorded-fixture-tap'), true);

    const stale = await fetch(`${base}/tap`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        ref: 'e999',
        hash: 'missing',
        fixtureId: snapshot.fixtureId,
        kind: 'recorded-fixture-tap',
      }),
    });
    const staleBody = await stale.text();
    assert.equal(staleBody.includes('refStale'), true);
    assert.doesNotMatch(staleBody, /"x"\s*:/);
    assert.doesNotMatch(staleBody, /"y"\s*:/);
  } finally {
    if (server) await new Promise((resolveClose) => server.close(resolveClose));
    delete process.env.SPIKE_ROOT;
    rmSync(spikeRoot, { recursive: true, force: true });
    rmSync(badRoot, { recursive: true, force: true });
    rmSync(cleanRoot, { recursive: true, force: true });
  }
});
