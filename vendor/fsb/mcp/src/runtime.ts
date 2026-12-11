import type { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { createServer } from './server.js';
import { WebSocketBridge } from './bridge.js';
import { TaskQueue } from './queue.js';
import { AgentScope } from './agent-scope.js';
import { detectMcpClientInventory } from './client-inventory.js';
import { registerAutopilotTools } from './tools/autopilot.js';
import { registerTriggerTools } from './tools/triggers.js';
import { registerManualTools } from './tools/manual.js';
import { registerReadOnlyTools } from './tools/read-only.js';
import { registerScreenshotTools } from './tools/screenshots.js';
import { registerObservabilityTools } from './tools/observability.js';
import { registerVaultTools } from './tools/vault.js';
import { registerCapabilityTools } from './tools/capabilities.js';
import { registerResources } from './resources/index.js';
import { registerPrompts } from './prompts/index.js';
import { registerPhonePrompts } from './phone/phone-prompts.js';
import { isPhoneAdvertised, isRemoteAdvertised } from './phone/tool-surface.js';
import { registerRemoteLongAction } from './relay/long-action.js';
import { registerBackTool } from './phone/back-tool.js';
import { setPhoneWording } from './phone/wording.js';
import { PHONE_TOOLS, registerPhoneTools } from './phone/parity-tools.js';

export type FSBRuntime = {
  server: McpServer;
  bridge: WebSocketBridge;
  queue: TaskQueue;
  agentScope: AgentScope;
};

type RuntimeOptions = {
  bridge?: WebSocketBridge;
  queue?: TaskQueue;
  agentScope?: AgentScope;
  phone?: boolean;
  remote?: boolean;
};

export function createRuntime(options: RuntimeOptions = {}): FSBRuntime {
  const bridge = options.bridge ?? new WebSocketBridge();
  const queue = options.queue ?? new TaskQueue();
  const agentScope = options.agentScope ?? new AgentScope();
  const server = createServer();
  setPhoneWording(options.phone === true);
  if (options.phone === true) {
    bridge.requirePhoneDevice();
    registerPhoneTools(server, bridge, queue);
    const original = server.tool;
    const allow = options.remote === true ? isRemoteAdvertised : isPhoneAdvertised;
    const parityNames = new Set(PHONE_TOOLS.map(({ name }) => name));
    server.tool = ((name: string, ...args: unknown[]) => {
      if (!allow(name) || parityNames.has(name)) return undefined;
      return Reflect.apply(original, server, [name, ...args]);
    }) as typeof server.tool;
  }

  if (typeof agentScope.setClientInfoSupplier === 'function') {
    agentScope.setClientInfoSupplier(() => server.server.getClientVersion?.() ?? null);
  }
  if (typeof agentScope.setClientInventorySupplier === 'function') {
    agentScope.setClientInventorySupplier(() => detectMcpClientInventory());
  }

  if (options.phone === true) {
    registerBackTool(server, bridge, queue, agentScope);
  }
  registerTriggerTools(server, bridge, queue, agentScope);
  registerManualTools(server, bridge, queue, agentScope, { phone: options.phone === true });
  registerReadOnlyTools(server, bridge, queue, agentScope);
  registerScreenshotTools(server, bridge, queue, agentScope);
  registerObservabilityTools(server, bridge, queue, agentScope);
  if (options.phone !== true) registerVaultTools(server, bridge, queue, agentScope);
  registerCapabilityTools(server, bridge, queue, agentScope);
  if (options.phone === true && options.remote === true) {
    registerRemoteLongAction((tool) => {
      server.tool(tool.name, tool.description, async (args: Record<string, unknown>) => {
        const result = await tool.call(args, `${tool.name}-${Date.now()}`);
        return { content: [{ type: 'text', text: JSON.stringify(result) }] };
      });
    });
  } else {
    registerAutopilotTools(server, bridge, queue, agentScope);
  }
  registerResources(server, bridge);
  if (options.phone === true) registerPhonePrompts(server);
  else registerPrompts(server);

  return { server, bridge, queue, agentScope };
}
