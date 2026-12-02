import type { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import type { WebSocketBridge } from '../bridge.js';
import type { TaskQueue } from '../queue.js';
import type { AgentScope } from '../agent-scope.js';
import { sendAgentScopedBridgeMessage } from '../agent-bridge.js';

export function backActionPayload(): { tool: 'back'; params: Record<string, never> } {
  return { tool: 'back', params: {} };
}

export function registerBackTool(
  server: McpServer,
  bridge: WebSocketBridge,
  queue: TaskQueue,
  agentScope: AgentScope,
): void {
  server.tool(
    'back',
    'Go back on the phone. This does not report a URL or a history depth.',
    {},
    async () => {
      const payload = backActionPayload();
      const result = await queue.enqueue('back', async () => {
        return sendAgentScopedBridgeMessage(bridge, agentScope, 'mcp:execute-action', payload);
      });
      if (result?.success !== true) {
        const errorCode = typeof result?.errorCode === 'string'
          ? result.errorCode
          : typeof result?.error === 'string'
            ? result.error
            : 'not-ready';
        return {
          content: [{
            type: 'text' as const,
            text: JSON.stringify({ success: false, tool: 'back', errorCode }),
          }],
          isError: true,
        };
      }
      return {
        content: [{
          type: 'text' as const,
          text: JSON.stringify({ success: true, tool: 'back', status: 'sent' }),
        }],
      };
    },
  );
}
