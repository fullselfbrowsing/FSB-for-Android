import { AsyncLocalStorage } from 'node:async_hooks';
import { createHash, randomUUID } from 'node:crypto';
import {
  McpServer,
  OAuthError,
  OAuthErrorCode,
  createMcpHandler,
  getOAuthProtectedResourceMetadataUrl,
  isLegacyRequest,
} from '@modelcontextprotocol/server';
import { getOAuthProtectedResourceMetadataUrl as expressMetadataUrl, requireBearerAuth } from '@modelcontextprotocol/express';
import { NodeStreamableHTTPServerTransport, toNodeHandler, toWebRequest } from '@modelcontextprotocol/node';
import express, { type Express, type Request, type Response } from 'express';
import { z } from 'zod/v4';
import { verifier } from './oauth.ts';
import { relayUrls } from './relay-urls.ts';
import type { RelayCaller } from '../../../vendor/fsb/mcp/src/relay/idempotency.js';
import { registerRemoteLongAction } from '../../../vendor/fsb/mcp/src/relay/long-action.js';

const relayCall = new AsyncLocalStorage<RelayCaller & { handle: string }>();

type RelaySession = {
  transport: NodeStreamableHTTPServerTransport;
  server: McpServer;
  ownerId: string;
};

export function buildRelayServer(): McpServer {
  const server = new McpServer({ name: 'fsb-phone', version: '0.0.0' });
  server.registerTool('ping', {
    title: 'Ping',
    description: 'Check that the relay is answering.',
    annotations: { readOnlyHint: true },
  }, async () => ({ content: [{ type: 'text', text: 'pong' }] }));
  registerRemoteLongAction((tool) => {
    server.registerTool(tool.name, {
      title: tool.title,
      description: tool.description,
      annotations: {
        title: tool.title,
        ...(tool.readOnly ? { readOnlyHint: true } : { destructiveHint: true }),
      },
      inputSchema: tool.inputSchema ? z.fromJSONSchema(tool.inputSchema) : z.looseObject({}),
    }, async (args) => {
      const caller = relayCall.getStore();
      if (!caller) return {
        content: [{ type: 'text', text: JSON.stringify({ success: false, errorCode: 'authentication_required' }) }],
        isError: true,
      };
      const input = { ...((args ?? {}) as Record<string, unknown>) };
      delete input.mcpReq;
      delete input.http;
      const result = await tool.call(input, caller.handle, caller);
      return {
        content: [{ type: 'text', text: JSON.stringify(result) }],
        isError: result.success === false,
      };
    });
  });
  return server;
}

function sessionIdOf(req: Request): string | undefined {
  const header = req.headers['mcp-session-id'];
  return Array.isArray(header) ? header[0] : header;
}

async function handleLegacy(sessions: Map<string, RelaySession>, ownerId: string, req: Request, res: Response): Promise<void> {
  const sessionId = sessionIdOf(req);
  if (sessionId) {
    const existing = sessions.get(sessionId);
    if (!existing || existing.ownerId !== ownerId) {
      res.status(404).type('application/json').json({ error: 'session_not_found' });
      return;
    }
    await existing.transport.handleRequest(req, res, req.body);
    return;
  }
  const server = buildRelayServer();
  const transport = new NodeStreamableHTTPServerTransport({
    sessionIdGenerator: () => randomUUID(),
    enableJsonResponse: true,
    onsessioninitialized(id: string) {
      sessions.set(id, { transport, server, ownerId });
    },
    onsessionclosed(id: string) {
      sessions.delete(id);
    },
  });
  await server.connect(transport);
  await transport.handleRequest(req, res, req.body);
}

export function attachFrontDoor(app: Express, origin: number | URL): void {
  const mcpUrl = new URL(relayUrls(origin).resource);
  const sessions = new Map<string, RelaySession>();
  const metadata = getOAuthProtectedResourceMetadataUrl(mcpUrl);
  if (expressMetadataUrl(mcpUrl) !== metadata) {
    throw new Error('protected-resource metadata URL drifted');
  }
  const auth = requireBearerAuth({
    verifier: {
      async verifyAccessToken(token: string) {
        try {
          return await verifier(token);
        } catch (error) {
          if (error instanceof OAuthError) throw error;
          throw new OAuthError(OAuthErrorCode.InvalidToken, 'invalid_token');
        }
      },
    },
    resourceMetadataUrl: metadata,
    expectedResource: mcpUrl,
  });
  const modern = toNodeHandler(createMcpHandler(buildRelayServer, { legacy: 'reject' }));
  const json = express.json({ limit: '1mb' });

  app.post('/mcp', json, auth, (req: Request, res: Response) => {
    const ownerId = req.auth?.extra?.relayOwnerId;
    if (typeof ownerId !== 'string' || !req.auth?.token) {
      res.status(401).type('application/json').json({ error: 'invalid_token' });
      return;
    }
    const header = req.header('idempotency-key')?.trim();
    if (header && header.length > 128) {
      res.status(400).type('application/json').json({ error: 'invalid_idempotency_key' });
      return;
    }
    const body = req.body as { id?: unknown } | undefined;
    const bodyId = typeof body?.id === 'string' || typeof body?.id === 'number' ? String(body.id) : undefined;
    const handle = header || bodyId || randomUUID();
    const tokenScope = createHash('sha256').update(req.auth.token).digest('base64url');
    const invocationScope = header ? 'header' : JSON.stringify(['rpc', tokenScope, sessionIdOf(req) ?? '']);
    relayCall.run({ handle, ownerId, invocationScope }, () => {
      void routePost(ownerId, req, res);
    });
  });

  async function routePost(ownerId: string, req: Request, res: Response): Promise<void> {
    try {
      const probe = await toWebRequest(req, req.body);
      if (await isLegacyRequest(probe)) {
        await handleLegacy(sessions, ownerId, req, res);
        return;
      }
      await modern(req, res, req.body);
    } catch {
      if (!res.headersSent) {
        res.status(400).type('application/json').json({
          jsonrpc: '2.0',
          error: { code: -32602, message: 'invalid request' },
          id: null,
        });
      }
    }
  }
  app.get('/mcp', auth, routeLegacy);
  app.delete('/mcp', auth, routeLegacy);

  function routeLegacy(req: Request, res: Response): void {
    const ownerId = req.auth?.extra?.relayOwnerId;
    if (typeof ownerId !== 'string') {
      res.status(401).type('application/json').json({ error: 'invalid_token' });
      return;
    }
    void handleLegacy(sessions, ownerId, req, res);
  }
}
