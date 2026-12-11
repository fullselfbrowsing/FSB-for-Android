import { createServer, type IncomingMessage } from 'node:http';
import type { AddressInfo } from 'node:net';
import type { Duplex } from 'node:stream';
import express, { type Request, type Response } from 'express';
import { acceptDeviceUpgrade } from './device-socket.ts';
import { attachFrontDoor } from './front-door.ts';
import { attachPhonePage } from './phone-page.ts';
import { attachAuthorization } from './oauth.ts';
import { relayUrls } from './relay-urls.ts';

export type Harness = {
  url: string;
  port: number;
  address: string;
  logs: string[];
  close: () => Promise<void>;
};

const jsonPaths = ['/phone'];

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

export async function startHarness(options: { publicOrigin?: URL } = {}): Promise<Harness> {
  if (options.publicOrigin) relayUrls(options.publicOrigin);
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
  const deviceConnections = new Set<Duplex>();
  server.on('upgrade', (req: IncomingMessage, socket: Duplex, head: Buffer) => {
    const url = new URL(req.url ?? '/', 'http://127.0.0.1');
    if (url.pathname === '/device') {
      deviceConnections.add(socket);
      socket.once('close', () => deviceConnections.delete(socket));
      acceptDeviceUpgrade(req, socket, head, url);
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

  const origin = options.publicOrigin ?? info.port;
  const authorization = attachAuthorization(app, origin);
  attachFrontDoor(app, origin);
  attachPhonePage(app, origin);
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
        for (const socket of deviceConnections) socket.destroy();
        server.close((error) => (error ? reject(error) : resolve()));
      }),
  };
}
