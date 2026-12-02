import { randomUUID } from 'node:crypto';
import { currentBindingId, dispatchFrame, type DeviceResult } from './device-hub.ts';
import { inflightCall, invocationKey, recall, remember, trackInflight } from './idempotency.ts';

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
): Promise<DeviceResult> {
  const bindingId = currentBindingId() ?? 'disconnected';
  const key = invocationKey(bindingId, handle);
  const cached = recall(key);
  if (cached) return cached;
  const pending = inflightCall(key);
  if (pending) return pending;
  const call = trackInflight(key, send(bindingId, name, args));
  const result = await call;
  remember(key, result);
  return result;
}

async function send(bindingId: string, name: string, args: Record<string, unknown>): Promise<DeviceResult> {
  if (bindingId === 'disconnected') {
    return { success: false, errorCode: 'device_disconnected', mayHaveExecuted: false };
  }
  const params = { ...args };
  delete params.mcpReq;
  delete params.http;
  const type = reads[name] ?? 'mcp:execute-action';
  const payload = type === 'mcp:execute-action' ? { tool: name, params } : params;
  const result = await dispatchFrame({
    bindingId,
    id: randomUUID(),
    type,
    payload,
  });
  if (result.payload && result.success) {
    return { success: true, payload: result.payload };
  }
  return {
    success: false,
    errorCode: result.errorCode ?? 'device_disconnected',
    mayHaveExecuted: result.mayHaveExecuted ?? false,
  };
}
