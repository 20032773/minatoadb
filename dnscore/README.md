# dnscore: Rust DNS packet library

`minato_dns` handles the DNS packets of the VPN mode, called from Java through JNI
(`org.adaway.vpn.dns.NativeDns`):

- read the DNS queries the applications write into the tunnel (IPv4 / IPv6, UDP, DNS question),
- build the answers of blocked queries (NOERROR with a short negative caching SOA record) and
  redirected queries (an A or AAAA record),
- wrap the upstream DNS answers in IP / UDP packets written back to the tunnel.

Deciding what to block stays in Java. The parsing never panics and never reads out of bounds:
anything that is not a UDP packet with a DNS query is ignored, and a panic would never cross the
JNI boundary (it gives a `null` result). It replaces the pcap4j and dnsjava code of the packet path
(dnsjava is still used by the DNS over HTTPS client).

## Build

The Gradle build does everything (`app/build.gradle`):

- `cargoBuild<Abi>` builds `libminato_dns.so` for each Android ABI with the NDK clang
  (Android 12, 16 KB page aligned) and `copyRustLib<Abi>` puts it in `app/build/rustJniLibs`,
- `cargoBuildHost` builds the library for the computer, loaded by the JVM unit tests
  (`DnsPacketProxyTest`).

Requirements: Rust (rustup) with the Android targets:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
```

## Tests

```sh
cargo test     # Rust unit tests, with 100 000 random packets
cargo clippy --all-targets
```
