import type { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { z } from 'zod';
import type { WebSocketBridge } from '../bridge.js';
import type { TaskQueue } from '../queue.js';
import { jsonSchemaToZod, type ToolDefinition } from '../tools/schema-bridge.js';
import type { MCPMessage, MCPMessageType } from '../types.js';
import { RECORDING_TOOLS } from './recording-tools.js';
import { OBSERVATION_TOOLS } from './observation-tools.js';
import { CAPABILITY_TOOLS } from './capability-tools.js';

export type PhoneTool = {
  name: string;
  type: MCPMessageType;
  description: string;
  readOnly: boolean;
  inputSchema: ToolDefinition['inputSchema'];
  timeoutMs?: number;
  validate?: (payload: Record<string, unknown>) => boolean;
};

const emptyInput = { type: 'object', properties: {}, required: [] } as const;
const entryId = { type: 'string', description: 'Opaque entry ID from the corresponding vault list.' };
const nodeRef = { type: 'string', description: 'Current Android snapshot field reference, such as e12.' };
const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const ref = /^e[1-9][0-9]{0,8}$/;

export const PHONE_TOOLS: readonly PhoneTool[] = [
  ...OBSERVATION_TOOLS,
  ...RECORDING_TOOLS,
  ...CAPABILITY_TOOLS,
  {
    name: 'list_credentials',
    type: 'mcp:list-credentials',
    description: 'List opaque IDs and masked login metadata for the foreground Android app.',
    readOnly: true,
    inputSchema: { ...emptyInput, required: [] },
  },
  {
    name: 'fill_credential',
    type: 'mcp:fill-credential',
    description: 'Fill the foreground app’s login on the phone after biometric approval.',
    readOnly: false,
    inputSchema: {
      type: 'object',
      properties: { credential_id: entryId, ref: nodeRef, username_ref: nodeRef },
      required: ['credential_id', 'ref'],
    },
    timeoutMs: 42_000,
    validate: (payload) => validIdAndRefs(payload, 'credential_id', ['ref', 'username_ref']),
  },
  {
    name: 'list_payment_methods',
    type: 'mcp:list-payments',
    description: 'List opaque IDs and masked card numbers saved for the foreground Android app.',
    readOnly: true,
    inputSchema: { ...emptyInput, required: [] },
  },
  {
    name: 'use_payment_method',
    type: 'mcp:use-payment-method',
    description: 'Fill a card number on the phone after approval and biometric authentication.',
    readOnly: false,
    inputSchema: {
      type: 'object',
      properties: { payment_method_id: entryId, ref: nodeRef },
      required: ['payment_method_id', 'ref'],
    },
    timeoutMs: 42_000,
    validate: (payload) => validIdAndRefs(payload, 'payment_method_id', ['ref']),
  },
];

function validIdAndRefs(payload: Record<string, unknown>, id: string, refs: string[]): boolean {
  if (typeof payload[id] !== 'string' || !uuid.test(payload[id])) return false;
  return refs.every((key) => {
    const value = payload[key];
    return value === undefined || (typeof value === 'string' && ref.test(value));
  });
}

export function phoneToolRequest(
  tool: PhoneTool,
  args: Record<string, unknown>,
): Omit<MCPMessage, 'id'> | undefined {
  const input = z.object(jsonSchemaToZod(tool.inputSchema)).safeParse(args);
  if (!input.success) return undefined;
  const payload = input.data;
  if (tool.validate && !tool.validate(payload)) return undefined;
  return { type: tool.type, payload };
}

export function registerPhoneTools(server: McpServer, bridge: WebSocketBridge, queue: TaskQueue): void {
  for (const tool of PHONE_TOOLS) {
    server.tool(tool.name, tool.description, jsonSchemaToZod(tool.inputSchema), async (args) => {
      const request = phoneToolRequest(tool, args);
      const invoke = async (): Promise<Record<string, unknown>> => {
        if (!request) return { success: false, errorCode: 'invalid_arguments' };
        if (!bridge.isConnected) return { success: false, errorCode: 'device_disconnected' };
        try {
          return await bridge.sendAndWait(request, { timeout: tool.timeoutMs });
        } catch {
          return { success: false, errorCode: 'phone_request_interrupted' };
        }
      };
      const result = tool.readOnly ? await invoke() : await queue.enqueue(tool.name, invoke);
      return {
        content: [{ type: 'text', text: JSON.stringify(result) }],
        isError: result.success === false,
      };
    });
  }
}
