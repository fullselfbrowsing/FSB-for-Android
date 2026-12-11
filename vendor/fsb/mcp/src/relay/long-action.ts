import { randomUUID } from 'node:crypto';
import { PHONE_ALLOWLIST } from '../phone/tool-surface.js';
import { PHONE_TOOLS, type PhoneTool } from '../phone/parity-tools.js';
import { currentBindingId, notifyDevice } from './device-hub.js';
import { dispatchTool } from './dispatch.js';
import { invocationKey, recall, remember } from './idempotency.js';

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

type TaskRecord = { handle: string; status: 'needs_provider' | 'stopped' };
const tasks = new Map<string, TaskRecord>();

export type RemoteTool = {
  name: string;
  title: string;
  description: string;
  readOnly: boolean;
  inputSchema?: PhoneTool['inputSchema'];
  call: (args: Record<string, unknown>, invocationHandle: string) => Promise<Record<string, unknown>>;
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

export async function runRemoteTask(invocationHandle: string): Promise<Record<string, unknown>> {
  const key = invocationKey('task', invocationHandle);
  const cached = recall(key);
  if (typeof cached?.payload?.handle === 'string') return { handle: cached.payload.handle };
  const handle = randomUUID();
  tasks.set(handle, { handle, status: 'needs_provider' });
  const bindingId = currentBindingId();
  if (bindingId) notifyDevice(bindingId, 'mcp:start-task', { handle });
  remember(key, { success: true, payload: { handle } });
  return { handle };
}

export function stopRemoteTask(handle: unknown): Record<string, unknown> {
  if (typeof handle !== 'string' || !tasks.has(handle)) {
    return { success: false, errorCode: 'handle_required' };
  }
  const task = tasks.get(handle)!;
  task.status = 'stopped';
  return { success: true, handle, stopped: true };
}

export function statusRemoteTask(handle: unknown): Record<string, unknown> {
  if (typeof handle !== 'string' || !tasks.has(handle)) {
    return { success: false, errorCode: 'handle_required' };
  }
  const task = tasks.get(handle)!;
  if (!hasProviderKey()) return { handle: task.handle, status: 'needs_provider' };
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
      call: async (args, handle) => dispatchTool(name, args, handle) as Promise<Record<string, unknown>>,
    });
  }
  register({
    name: 'run_task',
    title: 'Run task',
    description: described('run_task', 'Start a phone loop and return a handle.'),
    readOnly: false,
    call: async (_args, handle) => runRemoteTask(handle),
  });
  register({
    name: 'stop_task',
    title: 'Stop task',
    description: described('stop_task', 'Stop a phone loop by handle.'),
    readOnly: false,
    call: async (args) => stopRemoteTask(args.handle),
  });
  register({
    name: 'get_task_status',
    title: 'Get task status',
    description: described('get_task_status', 'Poll a phone loop by handle.'),
    readOnly: true,
    call: async (args) => statusRemoteTask(args.handle),
  });
}
