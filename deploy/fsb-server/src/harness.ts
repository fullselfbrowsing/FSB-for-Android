import { createServer, type IncomingMessage } from 'node:http';
import type { AddressInfo } from 'node:net';
import type { Duplex } from 'node:stream';
import express, { type Request, type Response } from 'express';
import { attachAuthorization } from './oauth.ts';

export type Harness = {
  url: string;
  port: number;
  address: string;
  logs: string[];
  close: () => Promise<void>;
};

const jsonPaths = [
  '/.well-known/oauth-protected-resource',
  '/.well-known/oauth-protected-resource/mcp',
  '/.well-known/oauth-authorization-server',
  '/phone',
];

function jsonUnauthorized(_req: Request, res: Response): void {
  res.status(401).type('application/json').json({ error: 'unauthorized' });
}

function rejectUpgrade(socket: Duplex, status: number): void {
  const reason = status === 401 ? 'unauthorized' : 'not_phone_relay';
  const body = JSON.stringify({ error: reason });
  socket.write(
    `HTTP/1.1 ${status} ${reason}\r\n` +
      'Content-Type: application/json\r\n' +
      `Content-Length: ${Buffer.byteLength(body)}\r\n` +
      'Connection: close\r\n\r\n' +
      body,
  );
  socket.destroy();
}

export async function startHarness(): Promise<Harness> {
  const logs: string[] = [];
  const app = express();
  app.disable('x-powered-by');

  app.use((req, res, next) => {
    const started = Date.now();
    res.on('finish', () => {
      logs.push(`${req.method} ${req.path} ${res.statusCode} ${Date.now() - started}`);
    });
    next();
  });

  const server = createServer(app);
  server.on('upgrade', (req: IncomingMessage, socket: Duplex, _head: Buffer) => {
    const path = new URL(req.url ?? '/', 'http://127.0.0.1').pathname;
    if (path === '/device') {
      rejectUpgrade(socket, 401);
      return;
    }
    rejectUpgrade(socket, 404);
  });

  await new Promise<void>((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', () => {
      server.removeListener('error', reject);
      resolve();
    });
  });

  const info = server.address() as AddressInfo | null;
  if (!info || info.address !== '127.0.0.1') {
    server.close();
    throw new Error('harness must bind 127.0.0.1');
  }

  const authorization = attachAuthorization(app, info.port);
  for (const path of jsonPaths) {
    app.all(path, jsonUnauthorized);
  }

  return {
    url: `http://127.0.0.1:${info.port}`,
    port: info.port,
    address: info.address,
    logs,
    close: () =>
      new Promise((resolve, reject) => {
        authorization.close();
        server.close((error) => (error ? reject(error) : resolve()));
      }),
  };
}
