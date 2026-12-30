# Deployment — Streaming Lab

Production URL: **https://streaming.alacranium.com**

## Architecture

```
GitHub Actions (verify → publish → deploy)
        │
        ├─ build & push ghcr.io/azael-tech-training/pirlo-rev-eng:latest
        │                                 (+ sha-<12>)
        └─ POST Coolify /api/v1/deploy (SSH loopback tunnel, app UUID)
                │
                ▼
        Coolify + Traefik on VPS
                │  Host: streaming.alacranium.com → http://127.0.0.1:80
                ▼
        Cloudflare Tunnel → container :8080 (GET /health)
```

The app is stateless (no persistent volume): templates and static assets are
baked into the image, and upstream data is cached in memory for 60s.

## Infrastructure (`infra/`)

Pulumi TypeScript stack `pirlo-infra/prod` uses the Coolify provider to manage:

- Coolify project `streaming`
- Coolify application `streaming` (`DockerImage` from GHCR, domain
  `http://streaming.alacranium.com`, `/health` health check, `256m` RAM cap,
  2 images kept, HTTP-only behind Cloudflare Tunnel)
- `PORT=8080` runtime env var
- Deployment resource (`waitForCompletion: true`)

Legacy identifiers kept to avoid recreating Coolify resources and breaking
package history: Pulumi stack/project name `pirlo-infra`, GitHub repo
`Azael-Tech-Training/pirlo-rev-eng`, and GHCR image
`ghcr.io/azael-tech-training/pirlo-rev-eng`.

### Apply infra changes

```bash
cd infra
npm install
npm run typecheck

# Coolify API is behind Cloudflare Access/IP allowlist; use an SSH loopback tunnel.
ssh -o ExitOnForwardFailure=yes -p "${VPS_PORT:-2222}" -N -L 18000:127.0.0.1:8000 "${VPS_USER}@${VPS_HOST}" &
SSH_PID=$!
trap 'kill $SSH_PID 2>/dev/null || true' EXIT

export COOLIFY_ENDPOINT="http://127.0.0.1:18000"
export COOLIFY_TOKEN="<coolify-api-token>"
PULUMI_CONFIG_PASSPHRASE="" pulumi up --stack prod --yes
```

## CI/CD (`.github/workflows/deploy.yml`)

1. **verify** — `go vet`, `go test`, Linux build.
2. **publish** — buildx push `:latest` and `:sha-<12>` to GHCR.
3. **deploy** — trigger Coolify deploy and poll until `finished`. The job opens
   an SSH tunnel to the VPS using a restricted deploy key, calls Coolify on
   `127.0.0.1:8000`, and waits for the deployment result.

Repository secrets:

| Secret | Purpose |
| --- | --- |
| `COOLIFY_TOKEN` | Coolify API token |
| `COOLIFY_APP_UUID` | Coolify application UUID |
| `VPS_HOST` / `VPS_PORT` / `VPS_USER` | SSH target host, port, and username |
| `VPS_SSH_KEY` | Restricted CI key (port-forward only to `127.0.0.1:8000`) |

## Cloudflare

- DNS + Tunnel public hostname: `streaming.alacranium.com` → HTTP
  `http://127.0.0.1:80` on the VPS Cloudflare Tunnel.
- Keep the Coolify domain as `http://` (`isForceHttpsEnabled: false`); the
  tunnel terminates TLS, so HTTPS on Traefik would cause redirect loops.

## Verification

```bash
curl -s https://streaming.alacranium.com/health          # 200 ok
curl -s -o /dev/null -w '%{http_code}\n' https://streaming.alacranium.com/home
```
