# OpenSSL static libraries

Replaces the `com.android.ndk.thirdparty:openssl:1.1.1q-beta-1` prefab package, which is
end-of-life and ships 4 KB page aligned shared libraries (Android 15+ 16 KB page devices then
run the app in page size compat mode).

- Version: OpenSSL 3.5.10 (LTS)
- Source: https://github.com/openssl/openssl/releases/download/openssl-3.5.10/openssl-3.5.10.tar.gz
- SHA-256: `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03`
- NDK: 30.0.16248370, API level 26
- Configure options: `no-shared no-tests no-docs no-apps no-engine no-module -fPIC`

| ABI         | Configure target | clang target                   |
|-------------|------------------|--------------------------------|
| arm64-v8a   | android-arm64    | aarch64-linux-android26        |
| armeabi-v7a | android-arm      | armv7a-linux-androideabi26     |
| x86         | android-x86      | i686-linux-android26           |
| x86_64      | android-x86_64   | x86_64-linux-android26         |

Each `<abi>/` folder holds `lib/libssl.a`, `lib/libcrypto.a` and that ABI's `include/`
(`openssl/configuration.h` differs per ABI).

## Rebuilding on Windows (Git Bash)

The scripts are in `scripts/`. They use Git Bash's Perl, small stand-ins for the Perl modules it
lacks (`scripts/perl-shim`) and the NDK `clang`. Put the source tarball in
`$OPENSSL_BUILD_DIR/dl/` (default `./openssl-build/dl/`), then for each ABI:

```sh
export ANDROID_NDK_ROOT=<Android SDK>/ndk/30.0.16248370
export PATH=$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/windows-x86_64/bin:$PATH
sh scripts/build-one.sh arm64-v8a android-arm64 aarch64-linux-android26
sh scripts/vendor.sh arm64-v8a
```
