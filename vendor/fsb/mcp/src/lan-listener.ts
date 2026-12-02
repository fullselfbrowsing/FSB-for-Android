import { createServer, type Server } from 'node:http';
import { WebSocketServer, type WebSocket } from 'ws';
import { readBridgeAuthState } from './bridge-auth.js';
import type { WebSocketBridge } from './bridge.js';
import { compareSecret } from './phone/device-session.js';
import { consumePairingToken } from './phone/pair-qr.js';

interface ListenerOptions {
  hub?: WebSocketBridge;
  host?: string;
  port?: number;
}

export class LanListener {
  private hub: WebSocketBridge | null;
  private httpServer: Server | null = null;
  private wss: WebSocketServer | null = null;

  constructor(options: ListenerOptions = {}) {
    this.hub = options.hub ?? null;
  }

  async start(options: { host: string; port: number }): Promise<void> {
    if (!this.hub) throw new Error('listener has no hub');
    const httpServer = createServer((_req, res) => {
      res.writeHead(404, { 'content-type': 'text/plain' });
      res.end('Not found');
    });
    const wss = new WebSocketServer({ noServer: true });
    httpServer.on('upgrade', (req, socket, head) => {
      wss.handleUpgrade(req, socket, head, (ws) => {
        wss.emit('connection', ws, req);
      });
    });
    wss.on('connection', (ws) => {
      this._hold(ws);
    });
    await new Promise<void>((resolve, reject) => {
      httpServer.once('error', reject);
      httpServer.listen(options.port, options.host, () => resolve());
    });
    this.httpServer = httpServer;
    this.wss = wss;
  }

  listeningPort(): number {
    const address = this.httpServer?.address();
    return address && typeof address === 'object' ? address.port : 0;
  }

  async close(): Promise<void> {
    const wss = this.wss;
    const httpServer = this.httpServer;
    this.wss = null;
    this.httpServer = null;
    if (wss) {
      await new Promise<void>((resolve) => wss.close(() => resolve()));
    }
    if (httpServer) {
      await new Promise<void>((resolve) => httpServer.close(() => resolve()));
    }
  }

  private _hold(ws: WebSocket): void {
    let identified = false;
    const finish = (): boolean => {
      if (identified) return false;
      identified = true;
      clearTimeout(timer);
      return true;
    };
    const onMessage = (data: Buffer | string): void => {
      if (!finish()) return;
      ws.off('message', onMessage);
      this._handleFirst(ws, typeof data === 'string' ? data : data.toString());
    };
    const timer = setTimeout(() => {
      if (!finish()) return;
      ws.off('message', onMessage);
      this._reject(ws);
    }, 4_000);
    ws.on('message', onMessage);
    ws.on('close', () => {
      finish();
    });
  }

  private _handleFirst(ws: WebSocket, raw: string): void {
    let parsed: Record<string, unknown> | null = null;
    try {
      const value = JSON.parse(raw) as unknown;
      if (value && typeof value === 'object' && !Array.isArray(value)) {
        parsed = value as Record<string, unknown>;
      }
    } catch {
      parsed = null;
    }
    const payload = parsed?.payload;
    const body = payload && typeof payload === 'object' && !Array.isArray(payload)
      ? payload as Record<string, unknown>
      : {};
    if (parsed?.type === 'device:pair' && typeof body.token === 'string') {
      const result = consumePairingToken({ token: body.token, now: Date.now() });
      if (!result.ok || !this.hub) {
        this._reject(ws);
        return;
      }
      this.hub.attachAuthenticatedDevice(ws, { authenticated: true, deviceId: result.deviceId });
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({
          type: 'device:paired',
          payload: {
            deviceId: result.deviceId,
            secret: result.secret,
            expiresAt: result.expiresAt,
          },
        }));
      }
      return;
    }
    if (parsed?.type === 'device:auth' && typeof body.secret === 'string') {
      const deviceId = this._deviceIdForSecret(body.secret);
      if (!deviceId || !this.hub) {
        this._reject(ws);
        return;
      }
      this.hub.attachAuthenticatedDevice(ws, { authenticated: true, deviceId });
      return;
    }
    this._reject(ws);
  }

  private _deviceIdForSecret(secret: string): string | null {
    const devices = readBridgeAuthState()?.devices ?? [];
    for (const record of devices) {
      if (typeof record.expiresAt === 'number' && Date.now() > record.expiresAt) continue;
      if (compareSecret(record.secret, secret)) return record.deviceId;
    }
    return null;
  }

  private _reject(ws: WebSocket): void {
    if (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING) {
      ws.close(1008, 'Pairing token rejected');
    }
  }
}
