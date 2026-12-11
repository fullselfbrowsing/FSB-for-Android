const publicOrigins = new Set([
  'https://fsb-server.fly.dev',
  'https://full-selfbrowsing.com',
]);

export function relayUrls(origin: number | URL): { issuer: string; resource: string; dial: string } {
  const base = typeof origin === 'number' ? new URL(`http://127.0.0.1:${origin}`) : origin;
  if (typeof origin !== 'number' && (!publicOrigins.has(base.origin) || base.href !== `${base.origin}/`)) {
    throw new Error('relay origin must be a configured public phone host');
  }
  const dial = new URL('/device', base);
  dial.protocol = base.protocol === 'https:' ? 'wss:' : 'ws:';
  return {
    issuer: new URL('/oauth', base).href,
    resource: new URL('/mcp', base).href,
    dial: dial.href,
  };
}
