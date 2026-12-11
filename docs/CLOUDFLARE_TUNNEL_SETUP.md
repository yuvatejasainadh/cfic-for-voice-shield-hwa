# Cloudflare Tunnel Setup Guide — CFIC × VoiceShield

This guide explains how to expose **only** the `api-gateway` service (`http://api-gateway:8000`) over HTTPS using a remotely managed Cloudflare Tunnel (`cloudflared`). Internal model services remain isolated on `cfic-internal-network`.

---

## 1. Create a Cloudflare Account & Add a Domain
1. Sign up or log in at [dash.cloudflare.com](https://dash.cloudflare.com).
2. Click **Add a Site** and enter your domain (e.g., `example.com` — placeholder).
3. Update your domain registrar's nameservers to the ones provided by Cloudflare and wait for DNS activation.

## 2. Create a Remotely Managed Tunnel
1. Open **Zero Trust** in the Cloudflare dashboard.
2. Navigate to **Networks → Tunnels**.
3. Click **Create a tunnel** → select **Cloudflared** → name it (e.g., `cfic-voiceshield-gateway`).

## 3. Obtain the Tunnel Token
1. In the **Install and run a connector** step, copy the tunnel token from the command (`--token <YOUR_TOKEN>`).
2. Never commit this token to Git or paste it into `docker-compose.yml`.

## 4. Configure the Token in `.env`
Add the token to your local `.env` file at the repository root (already gitignored):

```env
CLOUDFLARE_TUNNEL_TOKEN=your_real_cloudflare_tunnel_token_here
```

## 5. Configure the Public Hostname
In the Cloudflare Tunnel **Public Hostname** tab, add a route:
- **Subdomain**: `api` (example)
- **Domain**: `<your-domain.com>` (replace with your actual domain)
- **Service Type**: `HTTP`
- **Service URL**: `api-gateway:8000`

## 6. Start the Tunnel
```bash
docker compose up -d cloudflared
```

## 7. Verify the Public API
Replace `api.example.com` with your configured public hostname:
```bash
curl https://api.example.com/health
curl https://api.example.com/v1/health
```
Protected endpoints (`POST /api/v1/detect`, `POST /api/v1/risk-assessment`, `POST /api/v1/analyze`, `POST /v1/analyze`) continue to require the `X-API-Key` header.

## 8. Stop and Restart the Tunnel
```bash
# Stop only the tunnel
docker compose stop cloudflared

# Restart the tunnel
docker compose restart cloudflared
```

## 9. Troubleshooting
- **Authentication / Invalid Token**: Check `docker compose logs cloudflared`. Ensure `CLOUDFLARE_TUNNEL_TOKEN` in `.env` has no extra spaces or quotes.
- **DNS Not Resolving**: Verify the CNAME record for `api.<your-domain.com>` exists in Cloudflare DNS with Proxy (orange cloud) enabled.
- **Origin Connection Refused / 502**: Ensure `cfic-api-gateway` is healthy (`docker compose ps api-gateway`) and that the Cloudflare Public Hostname Service URL is `api-gateway:8000` (not `localhost:8000`).
- **Container Networking**: Confirm `cloudflared` and `api-gateway` share `cfic-public-network` in `docker-compose.yml`.
