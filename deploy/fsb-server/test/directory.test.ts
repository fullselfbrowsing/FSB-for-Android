import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { startHarness } from '../src/harness.ts';
import { accessToken } from './mcp-client.ts';

process.env.FSB_OIDC_COOKIE_KEYS = 'test-cookie-key-not-committed';

const persistence = 'The operator of this relay can see trees and screenshots in memory for the duration of the call. Nothing is persisted.';
const serverJsonPath = fileURLToPath(new URL('../../../vendor/fsb/mcp/server.json', import.meta.url));

describe('directory metadata', () => {
  test('server.json keeps stdio and names the remote MCP URL', () => {
    const doc = JSON.parse(readFileSync(serverJsonPath, 'utf8')) as {
      packages?: Array<{ transport?: { type?: string } }>;
      remotes?: Array<{ type?: string; url?: string }>;
    };
    assert.equal(doc.packages?.[0]?.transport?.type, 'stdio');
    assert.equal(doc.remotes?.[0]?.url, 'https://fsb-server.fly.dev/mcp');
    assert.equal(doc.remotes?.[0]?.type, 'streamable-http');
  });

  test('every remote tool has a title, a hint, and the persistence sentence', async () => {
    const harness = await startHarness();
    try {
      const token = await accessToken(harness);
      const response = await fetch(`${harness.url}/mcp`, {
        method: 'POST',
        headers: {
          authorization: `Bearer ${token}`,
          'content-type': 'application/json',
          accept: 'application/json, text/event-stream',
          'mcp-protocol-version': '2026-07-28',
          'mcp-method': 'tools/list',
        },
        body: JSON.stringify({
          jsonrpc: '2.0',
          id: 1,
          method: 'tools/list',
          params: {
            _meta: {
              'io.modelcontextprotocol/protocolVersion': '2026-07-28',
              'io.modelcontextprotocol/clientCapabilities': {},
            },
          },
        }),
      });
      const text = await response.text();
      const payload = text.includes('\ndata:')
        ? text.split('\n').filter((line) => line.startsWith('data:')).map((line) => line.slice(5).trim()).find((line) => line.startsWith('{')) ?? text
        : text;
      const tools = (JSON.parse(payload) as { result?: { tools?: Array<{ name: string; title?: string; description?: string; annotations?: Record<string, boolean> }> } }).result?.tools ?? [];
      assert.ok(tools.length > 0);
      for (const tool of tools) {
        if (tool.name === 'ping') continue;
        assert.equal(typeof tool.title, 'string', tool.name);
        assert.match(tool.description ?? '', /Nothing is persisted/);
        assert.equal(tool.description?.includes(persistence), true, tool.name);
        assert.equal(tool.annotations?.readOnlyHint === true || tool.annotations?.destructiveHint === true, true, tool.name);
      }
    } finally {
      await harness.close();
    }
  });
});
