# ArminVPN Deployment & Infrastructure Guide

## 1. Backend Subscription API

The `/backend` directory ships a minimal, zero-access-log FastAPI service behind Caddy (automatic HTTPS with TLS 1.2/1.3 and HSTS).

```bash
cd backend
cp .env.example .env
# Generate a strong admin key:
# openssl rand -hex 32
docker compose up -d --build
```

### Provision a Subscriber Token
```bash
curl -X POST https://vpn.example.com/admin/subscribers \
  -H "Authorization: Bearer $ARMINVPN_ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{"label": "device-1"}'
```

### Register a Verified VPN Node
```bash
curl -X POST https://vpn.example.com/admin/servers \
  -H "Authorization: Bearer $ARMINVPN_ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "Frankfurt DE-01",
    "protocol": "VLESS",
    "countryCode": "DE",
    "city": "Frankfurt",
    "host": "de01.example.com",
    "port": 443,
    "uri": "vless://<REAL_UUID>@de01.example.com:443?security=tls&sni=de01.example.com#Frankfurt%20DE-01"
  }'
```

In the Android app, open **Servers → Subscriptions** and enter:
- **URL:** `https://vpn.example.com/api/v1/servers`
- **Bearer Token:** the `avpn_...` token returned when creating the subscriber.

## 2. Hardening Checklist for VPN Nodes
- **Xray-core / VLESS+Reality / Trojan:** Serve behind valid TLS 1.3 certificates (or XTLS Reality); disable access logs (`"access": "none"`).
- **Shadowsocks-2022:** Use `2022-blake3-aes-256-gcm` or `chacha20-ietf-poly1305` only; never expose legacy RC4/CFB ciphers.
- **OpenVPN:** Use `AES-256-GCM`, `tls-crypt`, `remote-cert-tls server`, `verb 1` (no client traffic logs), and a dedicated private CA.
- **Firewall (UFW / nftables):** Allow only SSH (key-only), HTTPS (443), and your VPN listener ports. Block inbound database/API port `8080` from the public internet.
- **Android Kill Switch:** Advise users to enable **Settings → Network & internet → VPN → ArminVPN → Always-on VPN + Block connections without VPN** for OS-enforced zero-leak blocking.
