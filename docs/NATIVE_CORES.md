# Native Protocol Core Integration Guide

ArminVPN enforces a strict **zero-simulation** contract: the UI and `ArminVpnService` will **never** report a fake "Connected" state unless a real, maintained native tunnel core binary is linked into the APK and actively routing packets through Android's `VpnService` TUN descriptor.

## Current Runtime Status

| Protocol | Config Parser & Strict Validator | Real Reachability Probe | Native L3 Tunnel Core |
|---|---|---|---|
| VLESS / VMess / Trojan | Implemented (`ServerConfigParser`, `ServerConfigValidator`) | Real TCP + TLS SNI/hostname check | Attach `libv2ray.aar` + `hev-socks5-tunnel` |
| Shadowsocks (AEAD / 2022) | Implemented (SIP002 + legacy, blocks weak ciphers) | Real TCP reachability check | Attach `libsslocal.so` + `hev-socks5-tunnel` |
| OpenVPN (`.ovpn`) | Implemented (CA/remote/cipher/auth validation) | Real TCP reachability (UDP requires core) | Attach `ics-openvpn` core module |
| SOCKS5 (RFC 1928 / 1929) | Implemented | Real RFC 1928/1929 auth handshake | Attach `libhev-socks5-tunnel.so` |

## Wiring Each Core

All adapters implement `com.example.vpn.engine.VpnProtocolAdapter` and receive a `TunnelEnvironment` from `ArminVpnService`:

1. **`establishTun(sessionName, addressIpv4, prefixLength, dnsServer, mtu): ParcelFileDescriptor?`** — creates the OS TUN interface.
2. **`protectSocket(socket: Socket): Boolean`** — prevents routing loops on outbound VPN sockets.
3. **`protectFd(fd: Int): Boolean`** — protects native Go/Rust/C socket descriptors.

### 1. V2Ray / Xray (`V2RayProtocolAdapter`)
- Build or obtain `libv2ray.aar` from `2dust/AndroidLibXrayLite` (Go mobile build) and place it in `app/libs/libv2ray.aar`.
- Add `implementation(files("libs/libv2ray.aar"))` in `app/build.gradle.kts`.
- Use `ServerConfigParser.buildXrayJson(server, redactSecret = false)` to feed the local Xray instance (listening on `127.0.0.1:10808`).
- Route the Android TUN fd from `env.establishTun(...)` into `127.0.0.1:10808` via `hev-socks5-tunnel`.

### 2. Shadowsocks (`ShadowsocksProtocolAdapter`)
- Integrate `shadowsocks-rust` (`sslocal`) compiled via Android NDK for `arm64-v8a` and `armeabi-v7a` as `libsslocal.so` in `app/src/main/jniLibs/<abi>/`.
- Start `sslocal` bound to a local loopback SOCKS5 port, call `protectFd` on outbound sockets, and bridge TUN traffic using `hev-socks5-tunnel`.

### 3. OpenVPN (`OpenVpnProtocolAdapter`)
- Include the maintained `schwabe/ics-openvpn` core library module as a Gradle subproject.
- Pass the validated `.ovpn` payload from `server.rawConfig` (decrypted in memory from Room) to `OpenVPNThread` / `LaunchVPN` service binder.

### 4. SOCKS5 (`Socks5ProtocolAdapter`)
- Compile `heiher/hev-socks5-tunnel` with the Android NDK and place `libhev-socks5-tunnel.so` in `app/src/main/jniLibs/<abi>/`.
- Pass `tunFd.fd` from `env.establishTun(...)` and the server host/port/credentials into the native YAML config.
