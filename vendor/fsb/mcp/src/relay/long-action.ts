import { randomUUID } from 'node:crypto';
import { PHONE_ALLOWLIST } from '../phone/tool-surface.js';
import { PHONE_TOOLS, type PhoneTool } from '../phone/parity-tools.js';
import { currentBindingId, dispatchFrame, notifyDevice } from './device-hub.js';
import { dispatchTool } from './dispatch.js';
import { invocationKey, recall, remember, type RelayCaller } from './idempotency.js';

export const PERSISTENCE_SENTENCE = 'The operator of this relay can see trees and screenshots in memory for the duration of the call. Nothing is persisted.';

const reads = new Set<string>([
  'get_page_snapshot',
  'read_page',
  'get_text',
  'get_attribute',
  'list_tabs',
  'get_dom_snapshot',
  'capture_screenshot',
  'get_task_status',
]);

type TaskRecord = { handle: string; ownerId: string; bindingId: string; status: 'needs_provider' | 'stopped' };
const tasks = new Map<string, TaskRecord>();

export type RemoteTool = {
  name: string;
  title: string;
  description: string;
  readOnly: boolean;
  inputSchema?: PhoneTool['inputSchema'];
  call: (args: Record<string, unknown>, invocationHandle: string, caller?: RelayCaller) => Promise<Record<string, unknown>>;
};

function titleFor(name: string): string {
  const words = name.split('_');
  return words.map((word, index) => (index === 0 ? word.charAt(0).toUpperCase() + word.slice(1) : word)).join(' ');
}

function described(name: string, sentence: string): string {
  return `${sentence} ${PERSISTENCE_SENTENCE}`;
}

export function hasProviderKey(): boolean {
  return Boolean(process.env.FSB_PROVIDER_KEY);
}

export async function runRemoteTask(invocationHandle: string, caller?: RelayCaller): Promise<Record<string, unknown>> {
  if (!caller) return { success: false, errorCode: 'authentication_required' };
  const bindingId = currentBindingId(caller.ownerId);
  if (!bindingId) return { success: false, errorCode: 'device_disconnected' };
  const key = invocationKey(caller, bindingId, invocationHandle, 'task');
  const cached = recall(key)?.result;
  if (typeof cached?.payload?.handle === 'string') return { handle: cached.payload.handle };
  const handle = randomUUID();
  if (!notifyDevice(bindingId, 'mcp:start-task', { handle })) return { success: false, errorCode: 'device_disconnected' };
  tasks.set(handle, { handle, ownerId: caller.ownerId, bindingId, status: 'needs_provider' });
  remember(key, '', { success: true, payload: { handle } });
  return { handle };
}

export async function stopRemoteTask(handle: unknown, caller?: RelayCaller): Promise<Record<string, unknown>> {
  const task = typeof handle === 'string' ? tasks.get(handle) : undefined;
  if (!task || !caller || task.ownerId !== caller.ownerId) {
    return { success: false, errorCode: 'handle_required' };
  }
  if (task.status === 'stopped') return { success: true, handle, stopped: true };
  const reply = await dispatchFrame({
    id: randomUUID(),
    bindingId: task.bindingId,
    type: 'mcp:execute-action',
    payload: { tool: 'stop_task', params: { handle: task.handle } },
  });
  // After a reconnect the phone can confirm that the previously issued handle is gone.
  const absent = reply.errorCode === 'handle_not_found';
  if (!absent && (!reply.success || reply.payload?.status !== 'stopped' || reply.payload?.handle !== handle)) {
    return { success: false, handle, errorCode: reply.errorCode ?? 'stop_unconfirmed' };
  }
  task.status = 'stopped';
  return { success: true, handle, stopped: true, deviceNotified: true };
}

export function statusRemoteTask(handle: unknown, caller?: RelayCaller): Record<string, unknown> {
  const task = typeof handle === 'string' ? tasks.get(handle) : undefined;
  if (!task || !caller || task.ownerId !== caller.ownerId) {
    return { success: false, errorCode: 'handle_required' };
  }
  return { handle: task.handle, status: task.status };
}

export function registerRemoteLongAction(register: (tool: RemoteTool) => void): void {
  for (const name of PHONE_ALLOWLIST) {
    const phoneTool = PHONE_TOOLS.find((tool) => tool.name === name);
    const readOnly = phoneTool?.readOnly ?? reads.has(name);
    register({
      name,
      title: titleFor(name),
      description: described(name, phoneTool?.description ?? `Run ${name} on the connected phone.`),
      readOnly,
      inputSchema: phoneTool?.inputSchema,
      call: async (args, handle, caller) => dispatchTool(name, args, handle, caller, readOnly) as Promise<Record<string, unknown>>,
    });
  }
  register({
    name: 'run_task',
    title: 'Run task',
    description: described('run_task', 'Start a phone loop and return a handle.'),
    readOnly: false,
    call: async (_args, handle, caller) => runRemoteTask(handle, caller),
  });
  register({
    name: 'stop_task',
    title: 'Stop task',
    description: described('stop_task', 'Stop a phone loop by handle.'),
    readOnly: false,
    call: async (args, _handle, caller) => stopRemoteTask(args.handle, caller),
  });
  register({
    name: 'get_task_status',
    title: 'Get task status',
    description: described('get_task_status', 'Poll a phone loop by handle.'),
    readOnly: true,
    call: async (args, _handle, caller) => statusRemoteTask(args.handle, caller),
  });
}
