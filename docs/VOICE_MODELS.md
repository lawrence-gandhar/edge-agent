# Voice Models and Engine Research (Phase 11 research gate)

Checked on 2026-11-15.

## 1. Engine: sherpa-onnx
| Check | Result |
|---|---|
| Licence | Apache-2.0 (LICENSE file in the repository) |
| Capabilities | Streaming and offline STT, TTS, VAD, keyword spotting; Kotlin and Java API |
| Distribution | **Not on Maven Central under an official coordinate.** A search of Central found only a third-party repackage (`com.bihe0832.android:lib-sherpa-onnx`), which is rejected as a supply-chain risk. The project publishes Android bundles (`sherpa-onnx-vX-android.tar.bz2`, `-static-link-onnxruntime`) on GitHub releases |
| Releases | v1.13.8 (2026-09-10, about 2 months old), v2.0.0 (2026-10-23), v2.0.1 (2026-10-26). v2 is a major version only 3 weeks old |
| Size (compressed, all ABIs) | v1.13.8 static-link-onnxruntime 24.9 MB; v1.13.8 plain 170.7 MB; v2.0.1 plain 45.3 MB, static 34.9 MB. Only arm64-v8a and x86_64 `.so` files are kept in the app, so the APK growth is a fraction of this; measured in Phase 13: the debug APK went from 92.7 MB to 140.0 MB and the release APK from 67.9 MB to 114.0 MB (the two native libraries, 24 MB and 27 MB uncompressed, and the Kotlin API) |
| Decision | Pin **v1.13.8**; vendor its Kotlin API sources and the arm64-v8a and x86_64 `.so` files into `:voice:provider-sherpa` with the archive's SHA-256 recorded (ADR-043). Revisit v2.x after it has aged |
| Verified in Phase 13 | The Kotlin API signatures were read from the vendored sources and compiled against; the merged manifest has no `INTERNET` (`verify-manifest.ps1`, both variants); both `.so` files are 16 KB aligned (every LOAD segment `p_align` is 16384); the archive hash equals GitHub's published digest |

## 2. Speech-to-text model (chosen and measured in Phase 13)
`sherpa-onnx-streaming-zipformer-en-20M-2023-02-17-mobile` from the project's `asr-models` release. Licence **Apache-2.0** (the model card and the README in the archive). Exported from the icefall LibriSpeech pruned-transducer small streaming model (a model of about 20 million parameters). Archive SHA-256 `753a5362538539212442efbfb8dd5748db82e35e7deaec5330f49c56e81e40fd` (GitHub publishes no digest for this asset, so it is recorded here from the download). Rejected on licence: the Kroko models (a different licence), and on size: the 290 to 480 MB zipformers.

The bundle imported on the phone (`stt-en-zipformer-20M`, 77 MB of files, 71 MB zipped, zip SHA-256 `56b621e8b9f907f75b1b7381af885cf20c1f8e702a0cb5accfbfa7f229c6553c`) holds `encoder-epoch-99-avg-1.onnx`, `decoder-epoch-99-avg-1.onnx`, `joiner-epoch-99-avg-1.int8.onnx`, `tokens.txt`, `README.md` and an `asset.properties` with `kind=STT`, `language=en`, `version=2023-02-17`, `licence=Apache-2.0`, `modelType=zipformer`.

### What the measurements said (API 26 emulator, CPU, 2 threads)
| Measure | Result |
|---|---|
| Accuracy on the two recordings that ship with the model (LibriSpeech, 6.6 s and 16.7 s) | word error rate 5.6 % and 4.2 % (the test limit is 20 %) |
| Speed | 0.05 to 0.12 times real time (a 16.7 s recording in 0.9 s) |
| Native memory | 9 MB before, 110 MB with the model loaded, 15 MB after it is unloaded |
| Cancel | the microphone is released in under 1 ms after Stop (the limit is 100 ms) |
| int8 encoder instead of full precision | rejected: with the 32 MB int8 encoder, whole utterances were lost when speech began 0.25 or 0.5 s after the start; the 78 MB full-precision encoder is steadier |
| Start of utterance | the model drops the first words unless there is about half a second of silence before speech (alignment dependent: 0.25 s and 0.75 s lost words, 0.5 s and 1.0 s did not, with greedy search). Beam search (`modified_beam_search`) plus 0.5 s of silence fed before the audio and 0.5 s after it gave the full sentence at every lead-in tried (0 to 1 s) |
| `modelType` | the engine's own preset for this model sets `zipformer`; leaving it out was one of the causes of poor results, so the bundle declares it in `asset.properties` |

## 2a. Other voice models (later phases)
One small English streaming STT (a zipformer or similar transducer), one VAD (silero), one small TTS (a VITS or piper-style voice). Each must be permissively licensed; the licence, source URL, size and SHA-256 are recorded here when the model is picked. Nothing is downloaded by the app: models are imported by file picker or `adb push` (VOICE assets, Phase 12).

## 2b. Voice (text to speech) model (chosen and measured in Phase 14)
`vits-piper-en_US-ljspeech-medium-int8` from the engine project's `tts-models` release. Archive 21 MB, SHA-256 `24dc3bd77dd48c291e52c297878d3437c9492f245d823d7f6a06c4bbb67f4b6b`, equal to the digest GitHub publishes for that asset. One US English female voice, 22.05 kHz, "medium" quality, trained on the LJ Speech recordings, whose model card says **public domain**. The bundle on the phone (`tts-en-ljspeech`, 37 MB of 361 files) holds `en_US-ljspeech-medium.onnx`, `tokens.txt`, `espeak-ng-data/` (the phonemiser's data, 18 MB) and an `asset.properties` with `kind=TTS`, `language=en`, `version=2025-07-26`.

**Licence finding for the owner.** Every English voice the engine supports (Piper, Kokoro, Kitten, the icefall voices, all checked) reads `espeak-ng-data`, and the eSpeak NG project that makes it is **GPL-3.0**; the engine library we ship since Phase 13 links the eSpeak NG code (its strings are in `libsherpa-onnx-jni.so`). The voice data and the engine are permissive; the phonemiser is not. For a personal build nothing changes. If the app is ever distributed to other people, the owner must decide first (L116). Rejected for size: Kokoro (103 MB+), Kitten mini (156 MB), the `high` Piper voices (35 to 115 MB).

### What the measurements said (API 35 emulator, CPU, 2 threads)
| Measure | Result |
|---|---|
| A 3.2 s sentence | made in 3.5 s on the emulator including loading the voice (about 1.1 times real time while loading, faster once loaded); the first sound arrives after the first sentence |
| Understandable | the speech model hears the voice's sentence back with at most 40 % word error (test limit; the speech model is the weak link, see L109) |
| Memory | 14 MB before, 70 MB native with the voice loaded, 14 MB after it is unloaded |
| Cancel | the speaker is cut 0 to 6 ms after Stop; the engine finishes its current sentence in the background (up to about 1 s on the emulator) and the voice gate is held until then (L118) |
| Callback | the engine finds the audio callback by the name `invoke(float[])` returning `Integer`; a Kotlin lambda lacks it once compiled, so a real class is used and kept by R8 (a lambda crashed the process in the first run) |

## 2c. Wake word model (chosen and measured in Phase 16)
`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01` from the engine project's `kws-models` release (Apache-2.0, English, a 3.3 M-parameter streaming transducer trained on GigaSpeech). The full archive (17.6 MB) has SHA-256 `f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a`, equal to the release's `checksum.txt`. The bundle the app imports is the three full-precision parts (`encoder`, `decoder`, `joiner`, about 14 MB), `tokens.txt`, our `keywords.txt` and an `asset.properties` (`kind=KWS`, `modelType=zipformer2`); folder name `kws-en-gigaspeech`. No audio file may be in the bundle (the acceptance script scans for them).
| Finding | Detail |
|---|---|
| The `-mobile` archive (int8 encoder and joiner) | **rejected: the engine aborts the process** (`Ort::Exception ... /downsample/Reshape_1 ... Input shape {17,1,128}`) on the first audio, with either the int8 or the full-precision encoder from that archive. The full archive works. A native abort cannot be caught by the app, so a different wake word bundle must be tried on a device before anyone is given it (L130); the bundle above was. |
| The phrase file | one line per phrase: BPE tokens, then `@NAME` (optional `:boost` and `#threshold` before it). The tokens must be made with the model's own `bpe.model` (sentencepiece): a greedy split by hand (`▁HE Y ▁A GE N T`) was heard 0 times, the sentencepiece split (`▁HE Y ▁A G ENT`) was heard. `▁HE Y ▁COMP U TER` is "Hey computer". |
| Which phrase | measured with the voice speaking each phrase at three speeds in three sentences (9 tellings), plus 12 other sentences (near misses such as "Hey Alexa", "my computer is slow", "the secret agent") and 60 s of silence: "hey computer" 9/9 heard, 0 false accepts; "hey agent" 4/9 to 9/9 (varied between runs); "hey assistant" 4/9; "hey edge agent" 1/9. "Hey computer" is the default. The default thresholds were kept: a boost of 2.0 with threshold 0.15 did worse than none. |
| Soak (emulator, CPU, 1 thread) | 18 minutes of audio (a phrase and other speech every minute, 15 s of quiet between) in 35 s, 31 times faster than real time; 20 of 20 phrases heard; native memory 325 MB before and after; 8 load, listen and unload cycles: 120 MB before and after |
| Caveat | the speech is a synthetic voice, which is not how a person sounds in a kitchen: real false-accept and false-reject rates, noise and accents are on the physical-device checklist (L129) |

## 3. Rejected options
| Option | Why not |
|---|---|
| Android `SpeechRecognizer` | Default service can be network-backed; not guaranteed offline |
| Android system TTS | Same, unless a voice is installed offline; quality and availability vary by phone |
| Vosk + system TTS | Two stacks, system TTS problem remains |
| Whisper.cpp | Not streaming, heavier on CPU, needs a separate VAD and TTS |
| Third-party Maven repackage of sherpa-onnx | Unofficial binary of unknown provenance |
