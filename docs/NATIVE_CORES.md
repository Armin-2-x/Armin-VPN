# Native Protocol Core Integration Guide

ArminVPN enforces a strict **zero-simulation** contract: the UI and `ArminVpnService` will **never** report a fake "Connected" state unless a real, maintained native tunnel core binary is linked into the APK and actively routing packets through Android's `VpnService` TUN descriptor.

## Current Runtime Status

| Protocol | Config Parser & Strict Validator | Real Reachability Probe | Native L3 Tunnel Core |
|---|---|---|---|
| VLESS / VMess / Trojan | Implemented (`ServerConfigParser`, `ServerConfigValidator`) | Real TCP + TLS SNI/hostname check | **Bundled** via `io.github.toolshubofficial:libxray:26.12.22` + `com.zaneschepke:hevtunnel:1.0.1` |
| Shadowsocks (AEAD / 2022) | Implemented (SIP002 + legacy, blocks weak ciphers) | Real TCP reachability check | **Bundled** via `io.github.toolshubofficial:libxray:26.12.22` + `com.zaneschepke:hevtunnel:1.0.1` |
| OpenVPN (`.ovpn`) | Implemented (CA/remote/cipher/auth validation) | Real TCP reachability (UDP requires core) | Pending — attach `ics-openvpn` core module |
| SOCKS5 (RFC 1928 / 1929) | Implemented | Real RFC 1928/1929 auth handshake | **Bundled** via `com.zaneschepke:hevtunnel:1.0.1` |

## Wiring Each Core

All adapters implement `com.example.vpn.engine.VpnProtocolAdapter` and receive a `TunnelEnvironment` from `ArminVpnService`:

1. **`establishTun(sessionName, addressIpv4, prefixLength, dnsServer, mtu): ParcelFileDescriptor?`** — creates the OS TUN interface.
2. **`protectSocket(socket: Socket): Boolean`** — prevents routing loops on outbound VPN sockets.
3. **`protectFd(fd: Int): Boolean`** — protects native Go/Rust/C socket descriptors.

### 1. V2Ray / Xray & Shadowsocks (`V2RayProtocolAdapter`, `ShadowsocksProtocolAdapter`)
- Linked directly from Maven Central in `app/build.gradle.kts`:
  - `implementation("io.github.toolshubofficial:libxray:26.12.22")` (`XTLS/libXray`, MIT, `minSdk 21`, `arm64-v8a` / `armeabi-v7a` / `x86` / `x86_64`)
  - `implementation("com.zaneschepke:hevtunnel:1.0.1")` (`hev-socks5-tunnel`, `minSdk 24`)
- Registers `libXray.DialerController` so every outbound descriptor calls `env.protectFd(fd.toInt())` and never loops back through TUN.
- Uses `ServerConfigParser.buildXrayJson(server, redactSecret = false)` (strict TLS, IP-CIDR private LAN bypass without `geoip`/`geosite` asset dependencies), validates via `testXray`, and safely falls back to `convertShareLinksToXrayJson` only if `allowInsecure: true` is absent.
- Bridges the Android TUN descriptor from `env.establishTun(...)` into loopback `127.0.0.1:10808` via `org.amnezia.awg.hevtunnel.TProxyService` and reads live packet counters from `TProxyGetStats()`.

### 2. OpenVPN (`OpenVpnProtocolAdapter`)
- Include the maintained `schwabe/ics-openvpn` core library module as a Gradle subproject.
- Pass the validated `.ovpn` payload from `server.rawConfig` (decrypted in memory from Room) to `OpenVPNThread` / `LaunchVPN` service binder.

### 3. SOCKS5 (`Socks5ProtocolAdapter`)
- Uses `com.zaneschepke:hevtunnel:1.0.1` (`org.amnezia.awg.hevtunnel.TProxyService`) directly against the validated SOCKS5 host, port, and optional RFC 1929 credentials.
