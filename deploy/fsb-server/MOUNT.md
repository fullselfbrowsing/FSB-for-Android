# Mount delta for fsb-server

This package is a local stand-in for the existing Fly app `fsb-server`. It is not a second app. There is no second fly.toml app name. This run does not fly deploy.

The live process listens on port 3847. Apply these routes on that process, before `express.static` and before the HTML 404. A route registered after the HTML 404 never runs.

## Paths to add

- `POST /mcp`, plus legacy `GET /mcp` and `DELETE /mcp`
- `GET /.well-known/oauth-protected-resource`
- `GET /.well-known/oauth-protected-resource/mcp`
- `GET /.well-known/oauth-authorization-server`
- `GET /.well-known/oauth-authorization-server/oauth` rewritten into the authorization server
- `/oauth/*`
- WebSocket upgrade `/device`
- `GET /phone` and `POST /phone/revoke`

The `/device` upgrade branch is the first check inside the existing upgrade listener. `/ws` is unchanged after that branch. Do not send phone frames into the `/ws` handler.

## Relay origin and pairing

Pass the same trusted public origin to `attachAuthorization`, `attachFrontDoor`, and `attachPhonePage`. The supported public origins are `https://fsb-server.fly.dev` and `https://full-selfbrowsing.com`. The relay advertises the configured HTTPS resource and uses that host's WSS device URL in the pairing code. The local harness passes its numeric port and advertises loopback addresses.

Open `/phone` and enter the active MCP access token for the agent you want to pair. The page sends that token as a bearer header and keeps it in tab memory. Scan the displayed QR within 60 seconds and approve the named agent on the phone. A fresh OAuth authorization grant requires fresh pairing. Revocation and relay calls are scoped to the grant that created the pairing.

The local authorization server uses an in-memory adapter and a development consent flow. Connect the production owner identity and configure production authorization-server signing keys, cookie keys, and persistence before operating a public relay. The dashboard expects an existing access token and has no standalone owner sign-in.

The relay stores a bounded, short-lived receipt for mutation retries. Read requests use fresh device responses. Receipts omit tree text, screenshots, and mutation response payloads.

## Forbidden paths

These must not become the phone relay:

- `/ws`
- `/api/pair`
- `/dashboard`

Do not write trees, screenshots, or message bodies to `/data` or `fsb-data.db`.

## Request log

Log method, path, status, and duration. Do not log request bodies.

## Harness

The local harness binds `127.0.0.1` only. It does not call fly. It does not create a fly.toml.
