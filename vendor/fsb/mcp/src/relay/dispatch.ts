import { randomUUID } from 'node:crypto';
import { normalizeRefSelector } from '../phone/ref-selector.js';
import { PHONE_TOOLS, phoneToolRequest } from '../phone/parity-tools.js';
import { PARAM_TRANSFORMS, TOOL_REGISTRY } from '../tools/schema-bridge.js';
import { currentBindingId, dispatchFrame, type DeviceResult } from './device-hub.js';
import { fingerprintFrame, inflightCall, invocationKey, recall, remember, trackInflight, type RelayCaller } from './idempotency.js';

const reads: Record<string, string> = {
  get_page_snapshot: 'mcp:get-page-snapshot',
  read_page: 'mcp:read-page',
  get_dom_snapshot: 'mcp:get-dom',
  list_tabs: 'mcp:get-tabs',
  capture_screenshot: 'mcp:capture-screenshot',
};

export async function dispatchTool(
  name: string,
  args: Record<string, unknown>,
  handle: string,
  caller?: RelayCaller,
  readOnly = false,
): Promise<DeviceResult> {
  if (!caller) return { success: false, errorCode: 'authentication_required' };
  const bindingId = currentBindingId(caller.ownerId);
  if (!bindingId) return { success: false, errorCode: 'device_disconnected', mayHaveExecuted: false };
  const frame = frameFor(name, args);
  if (!frame) return { success: false, errorCode: 'invalid_arguments', mayHaveExecuted: false };
  if (readOnly) return send(bindingId, frame);

  const signature = fingerprintFrame([name, frame]);
  const key = invocationKey(caller, bindingId, handle);
  const conflict = { success: false, errorCode: 'idempotency_conflict' };
  const cached = recall(key);
  if (cached) return cached.fingerprint === signature ? cached.result : conflict;
  const pending = inflightCall(key);
  if (pending) return pending.fingerprint === signature ? pending.call : conflict;
  return trackInflight(key, signature, send(bindingId, frame).then((result) => {
    if (result.errorCode !== 'device_disconnected' || result.mayHaveExecuted) {
      remember(key, signature, replayReceipt(result));
    }
    return result;
  }));
}

function replayReceipt(result: DeviceResult): DeviceResult {
  return {
    success: result.success,
    ...(result.success ? {} : {
      errorCode: result.errorCode === 'device_disconnected' ? result.errorCode : 'action_failed',
    }),
    mayHaveExecuted: result.mayHaveExecuted,
  };
}

async function send(bindingId: string, frame: { type: string; payload: Record<string, unknown> }): Promise<DeviceResult> {
  const result = await dispatchFrame({
    bindingId,
    id: randomUUID(),
    type: frame.type,
    payload: frame.payload,
  });
  if (result.payload?.success === false) {
    return {
      success: false,
      errorCode: typeof result.payload.errorCode === 'string' ? result.payload.errorCode : result.errorCode ?? 'not-ready',
      mayHaveExecuted: result.mayHaveExecuted ?? false,
      payload: result.payload,
    };
  }
  if (result.payload && result.success) {
    return { success: true, payload: result.payload };
  }
  return {
    success: false,
    errorCode: result.errorCode ?? 'device_disconnected',
    mayHaveExecuted: result.mayHaveExecuted ?? false,
  };
}

const taskTools = new Set(['complete_task', 'partial_task', 'fail_task']);

function frameFor(name: string, args: Record<string, unknown>): { type: string; payload: Record<string, unknown> } | undefined {
  const phoneTool = PHONE_TOOLS.find((tool) => tool.name === name);
  if (phoneTool) return phoneToolRequest(phoneTool, args);
  const cleaned = { ...args };
  delete cleaned.mcpReq;
  delete cleaned.http;
  const transform = PARAM_TRANSFORMS[name];
  const params = normalizeRefSelector(transform ? transform(cleaned) : cleaned);
  if (taskTools.has(name)) return { type: 'mcp:task-status', payload: { tool: name, params } };
  const read = reads[name];
  if (read) return { type: read, payload: params };
  const tool = TOOL_REGISTRY.find((entry) => entry.name === name);
  const verb = tool?._contentVerb || tool?._cdpVerb || name;
  return { type: 'mcp:execute-action', payload: { tool: verb, params } };
}
