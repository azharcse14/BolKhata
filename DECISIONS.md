# Decisions

Checked on 2027-01-01 against the live repositories, published artifacts and the Hugging Face API.

## VERIFY items

### 1. TinyASR Android wrapper: usable, pinned to 0.1.2

| Question | Result |
|---|---|
| License | Apache-2.0, same as upstream |
| Version | `com.saitawngpha:tinyasr:0.1.2` |
| Repository | `https://raw.githubusercontent.com/saitawngpha/TinyASRAndroid/maven` (not on Maven Central) |
| ABIs, minSdk | arm64-v8a and x86_64, minSdk 24, 16 KB page aligned |
| Upstream commit | `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` |

API, read from source and compiled against:

```kotlin
val engine = TinyAsrEngine(modelFile: File, vadFile: File)   // unpacked .tzf and .onnx
engine.load()                                               // suspend, like all calls below
engine.startLive(language = "bn")
engine.push(samples: FloatArray): List<RecognitionEvent>    // Commit, Partial, Replace, EndOfTurn
engine.finishLive(): List<RecognitionEvent>
engine.cancelLive()
engine.close()                                              // not suspend, may block up to 2 s
MicrophoneCapture.chunks(): Flow<AudioChunk>                // 16 kHz mono, resampled if needed
LiveTranscript().apply(events).text
```

Risks:

- **Very new.** First released on 2027-01-01, no stars, one maintainer. Its Maven repository is a git branch that
  can be rewritten, so `gradle/verification-metadata.xml` pins the AAR's SHA-256. A changed file fails the build
  (tested with a wrong hash). Update the hash together with the version.
- **22 commits behind upstream** (`82df8aa`). The missing commits include live-session fixes, among them
  "preserve first word after sentence cuts". In our sentences the first word is usually the person's name.

Decision: use the wrapper. At the start of M3, take a newer release if there is one. If first words go missing on a
real phone, use the fallback in the spec: build upstream ourselves.

### 2. Model files: names, sizes and hashes

All repositories are public and not gated. Every file was confirmed to download without a login and to support HTTP
Range (206). `sizeBytes` and `sha256` are of the file as downloaded, so gzip files are hashed before unpacking.

| id | File | sizeBytes | License |
|---|---|---|---|
| asr-bn | `models/bn.tzf.gz` | 35834382 | Apache-2.0 |
| vad | `models/silero_vad.onnx.gz` | 1936861 | Apache-2.0 (repository license) |
| llm-light | `qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm` | 347251840 | Apache-2.0 |
| llm-mid | `Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm` | 1597922856 | Apache-2.0 |
| llm-best | `gemma-4-E2B-it.litertlm` | 2481831936 | Apache-2.0 |

| id | Commit | SHA-256 |
|---|---|---|
| asr-bn | `688bb321efd4609a4ff1378647faba0a6ce4e48e` | `acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791` |
| vad | `688bb321efd4609a4ff1378647faba0a6ce4e48e` | `4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13` |
| llm-light | `677c3daa175e7950962460ef052355a7f92e3049` | `2df6821ec12702dafd33915e7a1a1adc7c4b053f3672fd9555dfaf3a114c4139` |
| llm-mid | `60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b` | `c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e` |
| llm-best | `c6a1202a829ddd234650c1adaebfa7215c935c8b` | `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415` |

- `bn.tzf.gz` is the Bengali-only pack. `gu-bn-pa-si-or-as.tzf.gz` also has Bengali, but upstream's `models.json`
  assigns `bn` to the former.
- The Gemma file is 2.48 GB, not the 2.6 GB in the spec.
- `python3 tools/gen_manifest.py` writes these values to `app/src/main/assets/models.json`.

## Differences from the spec

### LiteRT-LM 0.21.0

- `sendMessageAsync` is deprecated and will be removed. Use `sendMessageStream`, which returns `Flow<Message>`.
  The other calls in the spec match.
- The GPU `uses-native-library` entries (`libOpenCL.so`, `libvndksupport.so`) already reach the merged manifest from
  the library, so the app does not repeat them.
- 0.17.0 and later need a Kotlin compiler of 2.3 or newer.

To check in M4:

- **llm-light context is 1280 tokens**, shared by the system prompt, four Bangla examples and the answer. Measure the
  prompt with `conversation.getTokenCount()` and shorten it if needed.
- **llm-light system instruction.** The file's header shows prompt prefixes for the user and model turns but none for
  a system turn. Confirm that `systemInstruction` reaches the model; otherwise put it in the user message.
- The model card reports an empty user turn since LiteRT-LM 0.18.0 for the *thinking* Qwen3 file, caused by its chat
  template. That template was not seen in the header of the `nothink` file we use. Confirm on a device.

### Toolchain

| Item | Version | Why |
|---|---|---|
| AGP / Gradle | 9.5.3 / 9.8.2 | Latest stable AGP; it needs Gradle 9.6 or newer |
| Kotlin | 2.5.0 | AGP bundles 2.2.10, too old for LiteRT-LM, so the root build file overrides it |
| compileSdk / targetSdk | 37.2 / 37 | Current Compose needs compileSdk 37.1 or newer; API 38 is still beta |
| For M1 | KSP 2.3.16, Room 2.8.5 | Compiled together with Kotlin 2.5.0 in a throwaway check |

Other dependencies are added in the milestone that first uses them.

### Ledger (M1)

- `normalizedName` keeps the honorific. If it were dropped, the UNIQUE column would stop করিম ভাই and করিম চাচা from
  both existing. Honorifics are dropped only when looking for similar names.
- An exact name is used directly. Otherwise, if any similar name exists (same without the honorific, or one letter
  different), the user chooses between those people and a new one.
- When a sentence marks an amount with টাকা or ৳, unmarked numbers are ignored: "২ কেজি চাল ১২০ টাকা" gives only 120.
- The parser also accepts সোয়া (+¼). It does not understand পয়সা; decimals such as ৫.৫০ work.
- An entry must be more than zero and at most 10,000 crore taka.

### Models (M2)

- The manifest has one more field, `unpackedBytes`, so that the free-space check is exact for gzip files.
- `ModelState.Downloading` has one more field, `waiting`, for when there is no suitable network. Otherwise a Wi-Fi only
  download without Wi-Fi looks stuck.
- Installed files are named with the first 8 digits of their hash, so a manifest update cannot be confused with an old file.
- Cancelling keeps the partial file, so that mobile data is not wasted; downloading again resumes. Deleting removes it.
- Network errors are retried 5 times with growing delays. A missing file, low storage or a wrong hash fails at once.
- The voice model and VAD are one row on the screen, because neither works alone. Importing a file is offered for
  language models only, and only the exact file in the manifest is accepted.
- No mirrors are configured yet: `mirrorUrl` is null for every model.

## Owner must test on a real phone

- M2: a large download with the screen off, over the owner's own Wi-Fi and mobile data. Some phone makers stop
  background work.
- M3: Bangla recognition in airplane mode, especially whether the first word (the name) is kept.
- M4: GPU and CPU loading, speed, memory and accuracy of each LLM.
