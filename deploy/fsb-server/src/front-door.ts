import { AsyncLocalStorage } from 'node:async_hooks';
import { randomUUID } from 'node:crypto';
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
import { verifier } from './oauth.ts';
import { dispatchTool } from '../../../vendor/fsb/mcp/src/relay/dispatch.ts';

const relayCall = new AsyncLocalStorage<{ handle: string }>();

type RelaySession = {
  transport: NodeStreamableHTTPServerTransport;
  server: McpServer;
};

const sessions = new Map<string, RelaySession>();

export function buildRelayServer(): McpServer {
  const server = new McpServer({ name: 'fsb-phone', version: '0.0.0' });
  server.registerTool('ping', {
    title: 'Ping',
    description: 'Check that the relay is answering.',
    annotations: { readOnlyHint: true },
  }, async () => ({ content: [{ type: 'text', text: 'pong' }] }));
  server.registerTool('click', {
    title: 'Click',
    description: 'Click a ref on the phone.',
  }, async (args) => {
    const handle = relayCall.getStore()?.handle ?? randomUUID();
    const result = await dispatchTool('click', args as Record<string, unknown>, handle);
    return {
      content: [{ type: 'text', text: JSON.stringify(result) }],
      isError: result.success === false,
    };
  });
  return server;
}

function sessionIdOf(req: Request): string | undefined {
  const header = req.headers['mcp-session-id'];
  return Array.isArray(header) ? header[0] : header;
}

async function handleLegacy(req: Request, res: Response): Promise<void> {
  const sessionId = sessionIdOf(req);
  if (sessionId) {
    const existing = sessions.get(sessionId);
    if (!existing) {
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
      sessions.set(id, { transport, server });
    },
    onsessionclosed(id: string) {
      sessions.delete(id);
    },
  });
  await server.connect(transport);
  await transport.handleRequest(req, res, req.body);
}

export function attachFrontDoor(app: Express, port: number): void {
  const mcpUrl = new URL(`http://127.0.0.1:${port}/mcp`);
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
    const header = req.header('idempotency-key')?.trim();
    const body = req.body as { id?: unknown } | undefined;
    const bodyId = typeof body?.id === 'string' || typeof body?.id === 'number' ? String(body.id) : undefined;
    const handle = header || bodyId || randomUUID();
    relayCall.run({ handle }, () => {
      void routePost(req, res);
    });
  });

  async function routePost(req: Request, res: Response): Promise<void> {
    try {
      const probe = await toWebRequest(req, req.body);
      if (await isLegacyRequest(probe)) {
        await handleLegacy(req, res);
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
  app.get('/mcp', auth, (req: Request, res: Response) => {
    void handleLegacy(req, res);
  });
  app.delete('/mcp', auth, (req: Request, res: Response) => {
    void handleLegacy(req, res);
  });
}
