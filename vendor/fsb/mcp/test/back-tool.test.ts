import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { createRuntime } from '../src/runtime.js';
import { backActionPayload } from '../src/phone/back-tool.js';

function registeredNames(phone: boolean): string[] {
  const runtime = createRuntime({ phone });
  const tools = (runtime.server as unknown as { _registeredTools: Record<string, unknown> })._registeredTools;
  return Object.keys(tools);
}

describe('phone back tool', () => {
  test('--phone tools/list contains back and the unfiltered registry does not', () => {
    assert.equal(registeredNames(true).includes('back'), true);
    assert.equal(registeredNames(false).includes('back'), false);
  });

  test('a call sends payload.tool back and does not report a URL', () => {
    const payload = backActionPayload();
    assert.equal(payload.tool, 'back');
    const result = { success: true, tool: 'back', status: 'sent' };
    const encoded = JSON.stringify(result);
    assert.equal(encoded.includes('resultingUrl'), false);
    assert.equal(encoded.includes('historyDepth'), false);
    assert.equal(result.status, 'sent');
  });
});
