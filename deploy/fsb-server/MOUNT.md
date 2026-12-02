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
- `GET /phone`

The `/device` upgrade branch is the first check inside the existing upgrade listener. `/ws` is unchanged after that branch. Do not send phone frames into the `/ws` handler.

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
