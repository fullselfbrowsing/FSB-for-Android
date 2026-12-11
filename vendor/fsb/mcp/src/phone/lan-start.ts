import { connect } from 'node:net';
import type { WebSocketBridge } from '../bridge.js';
import { LanListener } from '../lan-listener.js';
import { loadOrCreateLanIdentity, type LanIdentity } from './lan-identity.js';

/**
 * The Wi-Fi listener's port. The loopback hub keeps 7225 and the HTTP MCP
 * server and the native host keep 7226, so a browser FSB install on the same
 * computer is not disturbed.
 */
export const LAN_PORT = 7227;
export const LAN_HOST = '0.0.0.0';
const RETRY_MS = 5_000;

export interface PhoneLanOptions {
  port?: number;
  host?: string;
  /** Receives one line per event. Defaults to stderr, because stdout is the MCP channel. */
  log?: (line: string) => void;
  /** How long to wait before trying a port another process holds. */
  retryMs?: number;
}

export interface PhoneLanHandle {
  /** Stops listening and stops retrying. */
  close(): Promise<void>;
  /** The bound port, or 0 while this process is not listening. */
  port(): number;
  /** Resolves once the first attempt to listen has finished, whatever its outcome. */
  settled: Promise<void>;
}

function toStderr(line: string): void {
  process.stderr.write(`${line}\n`);
}

function errorCode(error: unknown): string {
  const code = (error as NodeJS.ErrnoException | null)?.code;
  return typeof code === 'string' ? code : 'unknown';
}

/**
 * Opens the TLS listener a phone on the same Wi-Fi dials. Never throws: the
 * MCP server keeps running over USB when the listener cannot start.
 *
 * Several MCP server processes can run at once and only one can hold the
 * port. The others wait and take over when it is released.
 */
export function startPhoneLan(bridge: WebSocketBridge, options: PhoneLanOptions = {}): PhoneLanHandle {
  const port = options.port ?? LAN_PORT;
  const host = options.host ?? LAN_HOST;
  const log = options.log ?? toStderr;
  const retryMs = options.retryMs ?? RETRY_MS;

  let closed = false;
  let listener: LanListener | null = null;
  let timer: NodeJS.Timeout | null = null;
  let waitingLogged = false;

  let identity: LanIdentity;
  try {
    identity = loadOrCreateLanIdentity();
  } catch {
    log('[FSB MCP] Wi-Fi listener not started: the identity file under ~/.fsb could not be read or created.');
    return { close: async () => {}, port: () => 0, settled: Promise.resolve() };
  }

  const attempt = async (): Promise<void> => {
    if (closed) return;
    const candidate = new LanListener({ hub: bridge });
    try {
      await candidate.start({ host, port, tls: { key: identity.keyPem, cert: identity.certPem } });
    } catch (error: unknown) {
      await candidate.close().catch(() => {});
      if (closed) return;
      if (errorCode(error) !== 'EADDRINUSE') {
        log(`[FSB MCP] Wi-Fi listener not started on port ${port} (${errorCode(error)}).`);
        return;
      }
      if (!waitingLogged) {
        waitingLogged = true;
        log(`[FSB MCP] Port ${port} is held by another process. This server will take over the Wi-Fi listener when it is free.`);
      }
      timer = setTimeout(() => {
        timer = null;
        void attempt();
      }, retryMs);
      timer.unref();
      return;
    }
    if (closed) {
      await candidate.close().catch(() => {});
      return;
    }
    listener = candidate;
    log(`[FSB MCP] Wi-Fi listener ready on port ${candidate.listeningPort()}.`);
  };

  const settled = attempt();

  return {
    settled,
    port: () => listener?.listeningPort() ?? 0,
    close: async () => {
      closed = true;
      if (timer) {
        clearTimeout(timer);
        timer = null;
      }
      const current = listener;
      listener = null;
      if (current) await current.close();
    },
  };
}

/** True when something accepts TCP connections on the port. Used to warn before a scan. */
export function probeListener(port: number = LAN_PORT, host = '127.0.0.1', timeoutMs = 500): Promise<boolean> {
  return new Promise((resolve) => {
    let settled = false;
    const socket = connect({ port, host });
    const finish = (answer: boolean): void => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      socket.destroy();
      resolve(answer);
    };
    const timer = setTimeout(() => finish(false), timeoutMs);
    socket.once('connect', () => finish(true));
    socket.once('error', () => finish(false));
  });
}
