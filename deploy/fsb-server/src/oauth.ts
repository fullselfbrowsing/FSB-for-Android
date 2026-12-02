import { randomBytes } from 'node:crypto';
import type { Express, Request, Response } from 'express';
import { errors, Provider } from 'oidc-provider';
import { clientDisplayName, renderConsentPage } from './consent.ts';

const publicResources = [
  'https://fsb-server.fly.dev/mcp',
  'https://full-selfbrowsing.com/mcp',
];
const claudeRedirect = 'https://claude.ai/api/mcp/auth_callback';
const testClientId = 'https://agent.example/oauth-client';
const live = new Set<Provider>();
const audiences = new WeakMap<Provider, Set<string>>();

export type VerifiedAccess = {
  token: string;
  clientId: string;
  scopes: string[];
  expiresAt: number;
  resource: URL;
};

type AccessArtifact = {
  exp?: number;
  aud?: string | string[];
  clientId?: string;
  scope?: string;
};

export function normalizeResource(value: string): string | undefined {
  try {
    const url = new URL(value);
    url.hash = '';
    if (url.pathname.length > 1 && url.pathname.endsWith('/')) {
      url.pathname = url.pathname.slice(0, -1);
    }
    return `${url.origin}${url.pathname}`;
  } catch {
    return undefined;
  }
}

function cookieKeys(): string[] {
  const raw = process.env.FSB_OIDC_COOKIE_KEYS?.trim();
  if (raw) {
    const keys = raw.split(',').map((part) => part.trim()).filter(Boolean);
    if (keys.length > 0) return keys;
  }
  return [randomBytes(32).toString('base64url')];
}

function isLoopbackCallback(value: string): boolean {
  try {
    const url = new URL(value);
    return url.protocol === 'http:'
      && (url.hostname === '127.0.0.1' || url.hostname === 'localhost')
      && url.pathname === '/callback';
  } catch {
    return false;
  }
}

function allowFetch(issuer: string, resources: Set<string>, clientId: string): boolean {
  let url: URL;
  try {
    url = new URL(clientId);
  } catch {
    return false;
  }
  if (url.protocol !== 'https:') return false;
  if (url.origin === new URL(issuer).origin) return false;
  for (const resource of resources) {
    if (url.href === resource || url.origin === new URL(resource).origin) return false;
  }
  return true;
}

function challenge(res: Response, metadataUrl: string): void {
  res.setHeader(
    'WWW-Authenticate',
    `Bearer error="invalid_token", resource_metadata="${metadataUrl}"`,
  );
  res.status(401).type('application/json').json({ error: 'invalid_token' });
}

function resourceOf(provider: Provider, aud: string | string[] | undefined): URL | undefined {
  const allowed = audiences.get(provider);
  const values = Array.isArray(aud) ? aud : [aud];
  for (const value of values) {
    if (typeof value !== 'string') continue;
    const normalized = normalizeResource(value);
    if (normalized && allowed?.has(normalized)) return new URL(normalized);
  }
  return undefined;
}

async function verifyWith(provider: Provider, token: string): Promise<VerifiedAccess | undefined> {
  const found = await provider.AccessToken.find(token) as AccessArtifact | undefined;
  if (!found || typeof found.exp !== 'number' || typeof found.clientId !== 'string') return undefined;
  const resource = resourceOf(provider, found.aud);
  if (!resource) return undefined;
  const scopes = typeof found.scope === 'string' ? found.scope.split(' ').filter(Boolean) : [];
  return { token, clientId: found.clientId, scopes, expiresAt: found.exp, resource };
}

export async function verifier(token: string): Promise<VerifiedAccess> {
  for (const provider of live) {
    const verified = await verifyWith(provider, token);
    if (verified) return verified;
  }
  throw new Error('invalid_token');
}

function resourceList(value: unknown): string[] {
  if (typeof value === 'string' && value) return [value];
  if (Array.isArray(value)) return value.filter((item): item is string => typeof item === 'string');
  return [];
}

export function attachAuthorization(app: Express, port: number): { close: () => void } {
  const issuer = `http://127.0.0.1:${port}/oauth`;
  const resource = normalizeResource(`http://127.0.0.1:${port}/mcp`)!;
  const allowed = new Set<string>([...publicResources, resource]);
  const metadataUrl = `http://127.0.0.1:${port}/.well-known/oauth-protected-resource`;

  const provider = new Provider(issuer, {
    clients: [
      {
        client_id: testClientId,
        client_name: 'Totally Not That Host',
        application_type: 'native',
        redirect_uris: [claudeRedirect, 'http://127.0.0.1/callback', 'http://localhost/callback'],
        grant_types: ['authorization_code', 'refresh_token'],
        response_types: ['code'],
        token_endpoint_auth_method: 'none',
      },
    ],
    clientAuthMethods: ['none', 'client_secret_basic', 'client_secret_post'],
    pkce: { required: () => true },
    cookies: { keys: cookieKeys() },
    async loadExistingGrant(ctx) {
      const grantId = ctx.oidc.result?.consent?.grantId;
      if (!grantId) return undefined;
      return ctx.oidc.provider.Grant.find(grantId);
    },
    findAccount: async (_ctx, id) => ({
      accountId: id,
      async claims() {
        return { sub: id };
      },
    }),
    interactions: {
      url(_ctx, interaction) {
        return `/oauth/interaction/${interaction.uid}`;
      },
    },
    renderError(ctx, out) {
      ctx.type = 'html';
      ctx.body = `<!doctype html><html><body><p>${String(out.error ?? 'error')}</p></body></html>`;
    },
    features: {
      clientCredentials: { enabled: false },
      userinfo: { enabled: false },
      devInteractions: { enabled: false },
      registration: { enabled: true },
      resourceIndicators: {
        enabled: true,
        async getResourceServerInfo(_ctx, indicator) {
          const normalized = normalizeResource(String(indicator));
          if (!normalized || !allowed.has(normalized)) throw new errors.InvalidTarget();
          return { scope: 'openid mcp', audience: normalized, accessTokenFormat: 'opaque' };
        },
      },
      clientIdMetadataDocument: {
        enabled: true,
        ack: 'draft-03',
        async allowFetch(_ctx, clientId) {
          return allowFetch(issuer, allowed, clientId);
        },
      },
    },
  });

  const original = provider.Client.prototype.redirectUriAllowed;
  provider.Client.prototype.redirectUriAllowed = function redirectUriAllowed(value: string) {
    if (original.call(this, value)) return true;
    return isLoopbackCallback(value) && this.redirectUris.some((allowedUri: string) => isLoopbackCallback(allowedUri));
  };

  audiences.set(provider, allowed);
  live.add(provider);

  app.get('/oauth/interaction/:uid', async (req: Request, res: Response) => {
    try {
      const details = await provider.interactionDetails(req, res);
      const clientId = String(details.params.client_id ?? '');
      const html = renderConsentPage({
        displayName: clientDisplayName(clientId),
        action: `/oauth/interaction/${details.uid}/confirm`,
      });
      res.status(200).type('html').send(html);
    } catch {
      res.status(400).type('application/json').json({ error: 'interaction_required' });
    }
  });

  app.post('/oauth/interaction/:uid/confirm', async (req: Request, res: Response) => {
    try {
      const details = await provider.interactionDetails(req, res);
      const accountId = details.session?.accountId ?? 'relay-operator';
      const grant = new provider.Grant({
        accountId,
        clientId: String(details.params.client_id),
      });
      grant.addOIDCScope('openid');
      for (const indicator of resourceList(details.params.resource)) {
        grant.addResourceScope(indicator, 'openid mcp');
      }
      const grantId = await grant.save();
      await provider.interactionFinished(req, res, {
        login: { accountId },
        consent: { grantId },
      }, { mergeWithLastSubmission: false });
    } catch {
      if (!res.headersSent) {
        res.status(400).type('application/json').json({ error: 'consent_failed' });
      }
    }
  });

  const callback = provider.callback();
  app.get('/.well-known/oauth-protected-resource', (_req, res) => {
    res.status(200).type('application/json').json({
      resource,
      authorization_servers: [issuer],
      bearer_methods_supported: ['header'],
    });
  });
  app.get('/.well-known/oauth-protected-resource/mcp', (_req, res) => {
    res.status(200).type('application/json').json({
      resource,
      authorization_servers: [issuer],
      bearer_methods_supported: ['header'],
    });
  });
  const rewriteAuthorizationServer = (req: Request, res: Response) => {
    const originalUrl = req.url;
    req.url = '/.well-known/oauth-authorization-server';
    callback(req, res, () => {
      req.url = originalUrl;
      if (!res.headersSent) {
        res.status(404).type('application/json').json({ error: 'not_found' });
      }
    });
  };
  app.get('/.well-known/oauth-authorization-server', rewriteAuthorizationServer);
  app.get('/.well-known/oauth-authorization-server/oauth', rewriteAuthorizationServer);
  app.use('/oauth', callback);
  app.all('/mcp', async (req: Request, res: Response) => {
    const header = req.headers.authorization;
    const match = typeof header === 'string' ? /^Bearer\s+(\S+)$/i.exec(header) : null;
    if (!match) {
      challenge(res, metadataUrl);
      return;
    }
    try {
      await verifier(match[1]);
      res.status(200).type('application/json').json({ ok: true });
    } catch {
      challenge(res, metadataUrl);
    }
  });

  return {
    close() {
      live.delete(provider);
      audiences.delete(provider);
    },
  };
}
