import type { IncomingMessage } from 'node:http';
import type { Duplex } from 'node:stream';
import { WebSocketServer } from 'ws';
import { bindDeviceSocket } from '../../../vendor/fsb/mcp/src/relay/device-hub.ts';

const sockets = new WebSocketServer({ noServer: true });
const forbiddenQuery = ['access_token', 'token', 'key', 'hash', 'secret'];

export function acceptDeviceUpgrade(req: IncomingMessage, socket: Duplex, head: Buffer, url: URL): void {
  for (const name of forbiddenQuery) {
    if (url.searchParams.has(name)) {
      socket.write('HTTP/1.1 401 unauthorized\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n{"error":"not_device_credential"}');
      socket.destroy();
      return;
    }
  }
  const header = req.headers.origin;
  const origin = Array.isArray(header) ? header[0] : header;
  sockets.handleUpgrade(req, socket, head, (ws) => {
    bindDeviceSocket(ws, typeof origin === 'string' ? origin : undefined);
  });
}
