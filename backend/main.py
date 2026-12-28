"""ArminVPN Server Management & Encrypted Subscription Delivery Backend.

Stores administrative keys and upstream node credentials strictly on the server
(environment variables / secret manager), never inside the Android APK.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
from contextlib import contextmanager
from datetime import datetime, timezone
from typing import Literal, Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Response, status
from pydantic import BaseModel, Field

DB_PATH = os.environ.get("ARMINVPN_DB_PATH", "/data/arminvpn.db")
ADMIN_API_KEY = os.environ.get("ARMINVPN_ADMIN_KEY", "")
PROVIDER_NAME = os.environ.get("ARMINVPN_PROVIDER_NAME", "ArminVPN Infrastructure")

app = FastAPI(title="ArminVPN Subscription API", version="1.0.0")


@contextmanager
def db_conn():
    os.makedirs(os.path.dirname(DB_PATH) or ".", exist_ok=True)
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    try:
        yield conn
        conn.commit()
    finally:
        conn.close()


def init_db() -> None:
    with db_conn() as conn:
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS servers (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                protocol TEXT NOT NULL,
                country_code TEXT NOT NULL DEFAULT '',
                city TEXT NOT NULL DEFAULT '',
                host TEXT NOT NULL,
                port INTEGER NOT NULL,
                uri TEXT,
                raw_config TEXT,
                tls_enabled INTEGER NOT NULL DEFAULT 1,
                sni TEXT DEFAULT '',
                transport TEXT DEFAULT 'tcp',
                path_or_service TEXT DEFAULT '',
                enabled INTEGER NOT NULL DEFAULT 1,
                updated_at TEXT NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS subscribers (
                id TEXT PRIMARY KEY,
                label TEXT NOT NULL,
                token_hash TEXT UNIQUE NOT NULL,
                active INTEGER NOT NULL DEFAULT 1,
                created_at TEXT NOT NULL
            )
            """
        )


init_db()


def hash_token(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def require_admin(authorization: Optional[str] = Header(default=None)) -> None:
    if not ADMIN_API_KEY or len(ADMIN_API_KEY) < 24:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="ARMINVPN_ADMIN_KEY is not configured (minimum 24 chars).",
        )
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Missing bearer token")
    supplied = authorization.removeprefix("Bearer ").strip()
    if not hmac.compare_digest(supplied, ADMIN_API_KEY):
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid admin token")


def require_subscriber(authorization: Optional[str] = Header(default=None)) -> str:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Missing subscriber token")
    raw_token = authorization.removeprefix("Bearer ").strip()
    digest = hash_token(raw_token)
    with db_conn() as conn:
        row = conn.execute(
            "SELECT id, active FROM subscribers WHERE token_hash = ?",
            (digest,),
        ).fetchone()
    if not row or not row["active"]:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid or revoked token")
    return str(row["id"])


class ServerIn(BaseModel):
    id: Optional[str] = None
    name: str = Field(min_length=1, max_length=120)
    protocol: Literal["VLESS", "VMESS", "TROJAN", "SHADOWSOCKS", "OPENVPN", "SOCKS5"]
    countryCode: str = Field(default="", max_length=2)
    city: str = Field(default="", max_length=80)
    host: str = Field(min_length=1, max_length=255)
    port: int = Field(ge=1, le=65535)
    uri: Optional[str] = None
    rawConfig: Optional[str] = None
    tlsEnabled: bool = True
    sni: str = ""
    transport: str = "tcp"
    pathOrService: str = ""


class SubscriberIn(BaseModel):
    label: str = Field(min_length=1, max_length=100)


@app.get("/health")
def health() -> dict:
    return {"status": "ok", "service": "arminvpn-backend"}


@app.post("/admin/subscribers", status_code=status.HTTP_201_CREATED)
def create_subscriber(body: SubscriberIn, _: None = Depends(require_admin)) -> dict:
    sub_id = secrets.token_hex(8)
    raw_token = f"avpn_{secrets.token_urlsafe(32)}"
    now = datetime.now(timezone.utc).isoformat()
    with db_conn() as conn:
        conn.execute(
            "INSERT INTO subscribers (id, label, token_hash, active, created_at) VALUES (?, ?, ?, 1, ?)",
            (sub_id, body.label.strip(), hash_token(raw_token), now),
        )
    # Token is returned once on creation and never stored in plaintext.
    return {"id": sub_id, "label": body.label.strip(), "token": raw_token}


@app.post("/admin/servers", status_code=status.HTTP_201_CREATED)
def upsert_server(body: ServerIn, _: None = Depends(require_admin)) -> dict:
    if not body.uri and not body.rawConfig:
        raise HTTPException(status_code=400, detail="Either 'uri' or 'rawConfig' is required.")
    payload_text = f"{body.uri or ''}\n{body.rawConfig or ''}".lower()
    if "allowinsecure=true" in payload_text or "allowinsecure=1" in payload_text or "cipher none" in payload_text:
        raise HTTPException(status_code=400, detail="Insecure TLS or plaintext cipher rejected.")

    server_id = body.id or secrets.token_hex(8)
    now = datetime.now(timezone.utc).isoformat()
    with db_conn() as conn:
        conn.execute(
            """
            INSERT INTO servers (
                id, name, protocol, country_code, city, host, port,
                uri, raw_config, tls_enabled, sni, transport, path_or_service, enabled, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)
            ON CONFLICT(id) DO UPDATE SET
                name=excluded.name, protocol=excluded.protocol, country_code=excluded.country_code,
                city=excluded.city, host=excluded.host, port=excluded.port, uri=excluded.uri,
                raw_config=excluded.raw_config, tls_enabled=excluded.tls_enabled, sni=excluded.sni,
                transport=excluded.transport, path_or_service=excluded.path_or_service, updated_at=excluded.updated_at
            """,
            (
                server_id, body.name.strip(), body.protocol, body.countryCode.upper(),
                body.city.strip(), body.host.strip(), body.port, body.uri, body.rawConfig,
                int(body.tlsEnabled), body.sni.strip(), body.transport.strip(),
                body.pathOrService.strip(), now,
            ),
        )
    return {"id": server_id, "updatedAt": now}


@app.delete("/admin/servers/{server_id}")
def delete_server(server_id: str, _: None = Depends(require_admin)) -> dict:
    with db_conn() as conn:
        conn.execute("DELETE FROM servers WHERE id = ?", (server_id,))
    return {"deleted": server_id}


@app.get("/api/v1/servers")
def get_subscription_manifest(_: str = Depends(require_subscriber)) -> dict:
    with db_conn() as conn:
        rows = conn.execute("SELECT * FROM servers WHERE enabled = 1 ORDER BY name ASC").fetchall()
    servers = [
        {
            "id": r["id"],
            "name": r["name"],
            "protocol": r["protocol"],
            "countryCode": r["country_code"],
            "city": r["city"],
            "host": r["host"],
            "port": r["port"],
            "uri": r["uri"],
            "rawConfig": r["raw_config"],
            "tlsEnabled": bool(r["tls_enabled"]),
            "sni": r["sni"],
            "transport": r["transport"],
            "pathOrService": r["path_or_service"],
        }
        for r in rows
    ]
    return {"version": 1, "provider": PROVIDER_NAME, "servers": servers}


@app.get("/api/v1/subscription/base64")
def get_subscription_base64(_: str = Depends(require_subscriber)) -> Response:
    with db_conn() as conn:
        rows = conn.execute(
            "SELECT uri FROM servers WHERE enabled = 1 AND uri IS NOT NULL AND uri != '' ORDER BY name ASC"
        ).fetchall()
    joined = "\n".join(r["uri"] for r in rows)
    encoded = base64.b64encode(joined.encode("utf-8")).decode("ascii")
    return Response(content=encoded, media_type="text/plain; charset=utf-8")
