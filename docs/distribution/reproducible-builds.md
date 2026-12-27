# Reproducible Builds and Verification Guide

This guide documents how third parties, researchers, and users can independently compile and verify bit-for-bit reproducible releases of the Ember ecosystem, including the Rust binaries (`ember`, `ember-server`, `ember-admin`) and the Android APK.

---

## 1. Verification Principles

1. **Deterministic Compiler Toolchain:** Pinned compiler versions ensure that AST lowerings, optimizations, and metadata generation produce bitwise identical object files.
2. **Normalized Metadata & Timestamps:** Embedded build timestamps are clamped using the standard `SOURCE_DATE_EPOCH` environment variable.
3. **Hermetic Environment:** Builds are executed without network access during the compilation phase, relying exclusively on pre-fetched, hash-checked dependencies (`Cargo.lock` and Gradle checksum verification).

---

## 2. Verifying Rust Binaries (`ember`, `ember-server`, `ember-admin`)

### 2.1 Pinned Environment
* **Rust Toolchain:** `rustc 1.100.0` or later (as indicated in Cargo workspace).
* **Target:** `x86_64-unknown-linux-gnu` (Linux release target) or host target.
* **Environment Configuration:**
  ```bash
  export SOURCE_DATE_EPOCH=$(git log -1 --pretty=%ct)
  export CARGO_HOME="$HOME/.cargo"
  export RUSTFLAGS="--remap-path-prefix=$PWD=/build"
  ```

### 2.2 Compilation Step
```bash
# Verify checksums of dependencies
cargo check --locked

# Compile release binaries with path remapping and LTO
cargo build --release --locked --bins
```

### 2.3 Checksum Generation
```bash
sha256sum target/release/ember target/release/ember-server target/release/ember-admin > SHA256SUMS.txt
```

---

## 3. Verifying the Android APK (`com.ember.mobile`)

### 3.1 Pinned Android Toolchain
* **Java Development Kit (JDK):** OpenJDK 17.0.10+
* **Android SDK:** Platform 37, Build-Tools 37.0.0
* **Android NDK:** 28.2.13676358
* **Gradle:** 9.6.0 via official wrapper
* **Android Gradle Plugin (AGP):** 9.5.0
* **Kotlin:** 2.4.10

### 3.2 Compilation Step

1. **Build Native Shared Libraries (`libember_android_bindings.so`):**
   ```bash
   # Windows:
   powershell -ExecutionPolicy Bypass -File android/build-native.ps1

   # Linux / macOS, from the repository root (same steps as scripts/check-android.sh):
   cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 \
     -o android/app/src/main/jniLibs build --manifest-path android-bindings/Cargo.toml --release
   cargo run --manifest-path android-bindings/Cargo.toml --features cli \
     --bin uniffi-bindgen -- generate \
     target/aarch64-linux-android/release/libember_android_bindings.so \
     --language kotlin --no-format --out-dir android/app/build/generated/uniffi/kotlin \
     --config android-bindings/uniffi.toml
   ```
   This compiles native binaries for `arm64-v8a`, `armeabi-v7a`, and `x86_64` and places them into `app/src/main/jniLibs/`.

2. **Assemble Unsigned APK:**
   ```bash
   cd android
   ./gradlew assembleRelease --no-daemon -Dorg.gradle.project.android.enableR8=true
   ```

### 3.3 Verifying APK Reproducibility (`diffoscope` and `apkdiff`)
To verify an APK downloaded from F-Droid or GitHub Releases against your local build:

```bash
# Using apksig / apkdiff to verify code and resource equivalence
apkdiff official-release.apk app/build/outputs/apk/release/app-release-unsigned.apk

# Inspecting internal differences (excluding signatures):
diffoscope official-release.apk app/build/outputs/apk/release/app-release-unsigned.apk
```
Any divergence in output must be traceable exclusively to APK signing blocks (`META-INF/*.RSA` and `META-INF/*.SF`).

---

## 4. Verifying the Web Receiver Bundle

The relay embeds the committed files in `web-receiver/dist/`. Rebuild them from the locked dependencies and compare:

```bash
cd web-receiver
npm ci
npm run build
git diff --exit-code -- dist
sha256sum dist/app.js dist/index.html dist/style.css
```

No diff means the bundle matches its source. CI runs the same check and prints the hashes. To check a running relay, compare those hashes with the files it serves at `/app.js`, `/` and `/style.css`. This shows what the relay served you, not what it serves to someone else (threat T3a).
