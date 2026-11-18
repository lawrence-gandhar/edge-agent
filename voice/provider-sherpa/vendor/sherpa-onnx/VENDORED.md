# Vendored: sherpa-onnx v1.13.8 (ADR-043)

Why vendored: the project publishes no official Maven Central artifact (a Central search found only a third-party
repackage, which is rejected). Everything here comes from the project's own v1.13.8 release and repository tag.
Licence: Apache-2.0 (see `LICENSE`, copied from the tag). Nothing in these files is edited.

## Native libraries (`../src/main/jniLibs/`)
Source: `sherpa-onnx-v1.13.8-android-static-link-onnxruntime.tar.bz2` from
https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.8 (ONNX Runtime linked in statically).
Archive SHA-256 `7583ca385ae7d981e65468455c2ea2c9f2da383921dccfc5658d0dc19d309e6f`, equal to the digest GitHub
publishes for that release asset. Only `arm64-v8a` and `x86_64` are kept (the phone and the emulator; the app's local
model runtime already requires a 64-bit device). Both are 16 KB page aligned (every LOAD segment `p_align` = 16384).

| File | SHA-256 |
|---|---|
| `arm64-v8a/libsherpa-onnx-jni.so` | `b4a53d915c19cb6d09b1cdc9a8084be54419b647aab9097ffdfb46f30c3c4dd8` |
| `x86_64/libsherpa-onnx-jni.so` | `968e24f61d1e4dae0d5e7860aded42fee45b0f804e1c5a42dfa49186864cefc4` |

## Kotlin API (`kotlin/`)
Source: `sherpa-onnx/kotlin-api/` at tag v1.13.8, https://github.com/k2-fsa/sherpa-onnx/tree/v1.13.8/sherpa-onnx/kotlin-api
Only what speech to text and text to speech need. The package stays `com.k2fsa.sherpa.onnx`, so this folder is outside the app's
architecture rules and detekt (like `build-logic`), and the rule "the engine is imported only by
`:voice:provider-sherpa`" still holds for everything else.

| File | SHA-256 |
|---|---|
| `OnlineRecognizer.kt` | `3204ff816361d99d94dda1e8c26681f6d4a5ad749a68d8fee93b4e8bb2b21d17` |
| `OnlineStream.kt` | `6b9f8de317e6a0bb51f0f29d940617b781cb31b190e1c725dd438231836c06ab` |
| `FeatureConfig.kt` | `829c7adc4db1324f21b9a9cbf5bf10eacf759714fe50956f48317c1ffef044f6` |
| `HomophoneReplacerConfig.kt` | `fe926b6413f4d87e67c41feb21b8363923a67cbd3a5eb687b76390a5f1f7db60` |
| `QnnConfig.kt` | `86c963f27677f690eb0d6639735052eba5e60d9f81ccd4c1df0aa831fd680d6f` |
| `Tts.kt` (Phase 14: `OfflineTts` and the voice configs; fetched from the same tag) | `1a2a19e247553f774c5abdfda8319ce9e1a44e21279b16dc2c63e963a82ea9b1` |
| `KeywordSpotter.kt` (Phase 16: the wake word; fetched from the same tag; its built-in model helpers are unused) | `6d8387534b942a979424a1d6721fd285f85df8bfca0ea392860f11fe06f31d06` |

## Upgrading
Download the new release asset, compare its SHA-256 with the digest on the release page, replace the files, update this
table, re-run the speech tests (Phase 13 device tests with a real model), and check the manifest (`verify-manifest.ps1`).
