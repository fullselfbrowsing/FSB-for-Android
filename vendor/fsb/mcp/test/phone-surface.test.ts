import assert from 'node:assert/strict';
import { describe, test } from 'node:test';
import { createRuntime } from '../src/runtime.js';
import {
  HIDDEN_PHONE_TOOLS,
  LATER_PHONE_TOOLS,
  PHONE_ALLOWLIST,
  advertisedPhoneTools,
  phoneDispatch,
  phoneDisconnectedWording,
} from '../src/phone/tool-surface.js';
import { PHONE_PROMPT_TEXT } from '../src/phone/phone-prompts.js';

function registeredNames(phone: boolean): string[] {
  const runtime = createRuntime({ phone });
  const tools = (runtime.server as unknown as { _registeredTools: Record<string, unknown> })._registeredTools;
  return Object.keys(tools);
}

describe('phone surface', { concurrency: false }, () => {
  test('--phone hides the ten tools and the later tools', () => {
    const phone = advertisedPhoneTools(registeredNames(false));
    const registered = new Set(registeredNames(true));
    for (const name of HIDDEN_PHONE_TOOLS) {
      assert.equal(phone.includes(name), false, name);
      assert.equal(registered.has(name), false, name);
    }
    for (const name of LATER_PHONE_TOOLS) {
      assert.equal(phone.includes(name), false, name);
      assert.equal(registered.has(name), false, name);
    }
    for (const name of phone) {
      assert.equal(PHONE_ALLOWLIST.includes(name), true, name);
    }
    const unfiltered = new Set(registeredNames(false));
    for (const name of PHONE_ALLOWLIST) {
      if (unfiltered.has(name)) assert.equal(phone.includes(name), true, name);
    }
  });

  test('a hidden call is an absence rather than a fake success', () => {
    for (const name of ['hover', 'run_task']) {
      const result = phoneDispatch(name);
      assert.equal(result.success, false);
      assert.equal(result.errorCode, 'TOOL_ABSENT');
    }
    assert.equal('forward' in phoneDispatch('click'), true);
    assert.equal(PHONE_PROMPT_TEXT.includes('run_task'), false);
    assert.equal(PHONE_PROMPT_TEXT.includes('stop_task'), false);
    assert.equal(PHONE_PROMPT_TEXT.includes('get_task_status'), false);
  });

  test('disconnected phone wording keeps the typed code and does not say content script', () => {
    const wording = phoneDisconnectedWording('extension_not_connected');
    assert.equal(wording.code, 'extension_not_connected');
    assert.equal(wording.text.toLowerCase().includes('content script'), false);
    assert.equal(wording.text.toLowerCase().includes('phone socket is not connected'), true);
  });
});
