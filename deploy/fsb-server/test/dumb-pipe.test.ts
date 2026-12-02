import assert from 'node:assert/strict';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const repoRoot = fileURLToPath(new URL('../../../', import.meta.url));
const docPath = join(repoRoot, 'docs', 'hardening', 'dumb-pipe.md');
const importPattern = /(?:\bfrom\s+|\bimport\s*\(|\brequire\s*\()\s*['"][^'"]*dumb-pipe(?:\.md)?[^'"]*['"]/;

function walk(dir: string, files: string[] = []): string[] {
  if (!existsSync(dir)) return files;
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === 'node_modules' || entry.name === '.git' || entry.name === 'build') continue;
    const path = join(dir, entry.name);
    if (entry.isDirectory()) {
      walk(path, files);
      continue;
    }
    if (entry.isFile()) files.push(path);
  }
  return files;
}

describe('dumb-pipe document', () => {
  test('the alternative is a document and is not implemented', () => {
    assert.equal(existsSync(docPath), true);
    const text = readFileSync(docPath, 'utf8');
    assert.match(text, /not implemented/i);
    assert.match(text, /phone is not the MCP server/i);
    assert.match(text, /keys do not move to the phone/i);
    assert.match(text, /OAuth stays on the relay/i);
  });

  test('android and vendor/fsb do not import the document', () => {
    const roots = [join(repoRoot, 'android'), join(repoRoot, 'vendor', 'fsb')];
    for (const root of roots) {
      for (const path of walk(root)) {
        if (!statSync(path).isFile()) continue;
        const bytes = readFileSync(path);
        if (bytes.includes(0)) continue;
        const text = bytes.toString('utf8');
        assert.equal(importPattern.test(text), false, relative(repoRoot, path));
        assert.equal(text.includes('docs/hardening/dumb-pipe'), false, relative(repoRoot, path));
      }
    }
  });
});
