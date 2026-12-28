# Experiment: the Rust core in the browser

**Not part of Ember.** Nothing here is built, served or shipped with it, and it has not been reviewed. It answers one question from the Receive design: can a browser run the same core as the app, unchanged?

Yes. The core compiles for `wasm32-unknown-unknown` without changes. All vectors pass in Chromium, and what it seals can be opened by the code the web receiver uses today.

```bash
rustup target add wasm32-unknown-unknown
```

```bash
RUSTFLAGS='--cfg getrandom_backend="wasm_js"' cargo build --release --target wasm32-unknown-unknown --manifest-path experiments/browser-core/Cargo.toml
```

Then, with `wasm-bindgen` in the version that `Cargo.lock` names:

```bash
wasm-bindgen --target web --out-dir /tmp/browser-core experiments/browser-core/target/wasm32-unknown-unknown/release/browser_core_experiment.wasm
```

```bash
node experiments/browser-core/run.mjs /tmp/browser-core
```

Results and what follows from them: [docs/design/browser-large-files.md](../../docs/design/browser-large-files.md).
