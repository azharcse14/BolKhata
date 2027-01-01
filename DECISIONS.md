# Decisions

Checked on 2027-01-01 against the live repositories, published artifacts and the Hugging Face API.

## VERIFY items

### 1. TinyASR: our own build of upstream, not the wrapper

The wrapper (`com.saitawngpha:tinyasr:0.1.2`) has the right license (Apache-2.0) and a working API, and M0 to M2
depended on it. It was replaced in M3, using the fallback named in the spec, because it contains an upstream version
from before several live-recognition fixes and no newer release exists.

Measured on a computer with the real Bangla model and synthetic speech (6 test sentences, 60 recordings that start
just before or during the first word):

| Upstream commit | Recordings with lost words |
|---|---|
| `c2e03f2` (in the wrapper) | 7 of 60. "রহিম আড়াইশো টাকা শোধ করল" became "রহিম রায়", losing the amount |
| `82df8aa` (ours) | 0 of 60 |

Half a second of silence in front helped the old version only partly (3 of 60).

- `tools/build_tinyasr.sh` builds the pinned commit and `tinyasr_jni.c` with the installed NDK (28.2).
  `libtinyasr_jni.so` is committed, so CI and other developers need neither Rust nor the NDK.
- `cargo-ndk` is not needed: upstream builds as a static library, which the NDK's clang links.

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

- The questions left open for M4 (context size of `llm-light`, whether `systemInstruction` arrives, empty user turns)
  are settled: see "Understanding a sentence".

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

### Speech (M3)

- **Listening ends at the first finished sentence** (TinyASR settles one after a pause of about 1.6 s), when the user
  taps stop, or after 8 s in which nothing was recognized.
- **Silence becomes "তাই".** The Bangla model invents this word at the end of silent audio. Ending at the first sentence
  avoids it after speech, and a result of only "তাই" counts as silence.
- **Default beam width (4).** Over 82 recordings it lost 7 key words; width 2 lost 18 and width 1 lost 25.
- A long pause in the middle can still, rarely, lose the words between two pauses. The confirm card (M4) covers this.
- Listening stops when the app goes to the background.
- `TinyAsrEngineTest` runs the real model on recordings placed on the device; without them it is skipped.

For M4, from the synthetic speech: amounts often arrive as words without spaces (পাঁচশ, আড়াইশো), নিল as নীল, ভাইয়ের as
ভাইজের, and ষাট (60) was heard as সাত (7). So the rule-based parser needs spelling variants, and the amount must stay
easy to see and correct on the card.

### Understanding a sentence (M4)

**The keyword rules run first; the language model is asked only when they do not find everything.** The spec has it the
other way round. Measured on a computer with the same app code and the real models, on 55 sentences (39 used while
writing the rules, 16 new ones):

| | Model alone | Rules first, then model | Average time of a model answer |
|---|---|---|---|
| Rules, no model | | 45 of 55 (38 of 39 and 7 of 16) | |
| Qwen3 0.6B (`llm-light`) | 14 | 45 | 6 s |
| Qwen2.5 1.5B (`llm-mid`) | 41 | 48 | 11 s |
| Gemma 4 E2B (`llm-best`) | 43 | 47 | 9 s |

The times were taken on a busy computer and say nothing about a phone. Afterwards two things were fixed that these
numbers do not include: Gemma's habit of writing the type as the intent (5 sentences), and a few words missing in the
rules. The 16 new sentences are therefore no longer unseen; real sentences from users are needed for a fair number.

- **`llm-light` was dropped** from the model list (owner's decision, January 2027). It added nothing over the rules: it
  copied names and notes from the examples in the prompt. Phones with less than 6 GB use the rules alone.
- **Six examples in the prompt, not four.** Without one for a question and one for an unrelated sentence, the models
  answered questions as if they were entries. The longest exchange was 678 tokens; `llm-light` allows 1280.
- **The prompt gives the model the parser's amounts** in brackets, so it picks one and never calculates.
- **If the model says EXPENSE or INCOME but names a person, the type is left empty** for the user to choose. Small models
  file credit as an expense this way.
- `systemInstruction` and the user turn do reach all three models.
- On an emulator (CPU), `llm-mid` alone got all 6 spec sentences right inside the app, in 5 to 9 s each, using 2.2 GB of
  memory. `llm-light` alone got 3, using 1 GB. The app, rules first, got all 6 with either.
- An answer is cut off at its first complete JSON object, after 200 tokens, or after 45 s; then the rules' result is used.
- A model whose GPU start fails, or crashes the app, uses the CPU from then on. Only the failing start has been tested.
- The card never fills in what was not said. The name is matched with the khata only when the user taps OK.
- A question about a person who is not in the khata under exactly that name lists the similar names with their balances.
- "I borrowed from X" has no entry type in the spec, so the rules do not turn it into credit given.
- Debug builds have a second launcher icon, "BolKhata check", which runs the spec's sentences through the real model.

### Errors, data and release (M5)

- **A model that kills the app is not started again.** Before a start the engine notes what it is starting. If the app
  then died of low memory or a native crash, the GPU is given up for the CPU, and the CPU for nothing; closing the app
  during a load does not count. The next smaller installed model is tried, and if none starts the mic screen says so
  and suggests a smaller one. Deleting and downloading the model again gives it another chance.
- **Calls.** Android silences the recording during a call instead of stopping it. The app checks for that and says that
  the microphone is not available.
- **Export** is a readable JSON file with every entry that is not deleted. It is not encrypted, and the app says so.
- **Import only adds.** Entries that are already there are skipped, and one wrong entry rejects the whole file.
- **A name that is only ভাই, আপা, চাচা or সাহেব is left empty**, because the real name was not heard.
- **R8** is on. LiteRT-LM ships no rules although its native code finds classes by name, so `proguard-rules.pro` keeps
  them. `licenses.txt` holds the licenses of everything in the APK, including LiteRT-LM's own notices.

To sign the release, the owner creates a key once and keeps it, with its passwords, outside the repository. Updates can
only be installed if they are signed with the same key.

```
keytool -genkeypair -v -keystore ~/bolkhata.jks -alias bolkhata -keyalg RSA -keysize 4096 -validity 10000
```

Then `keystore.properties` in the project folder (ignored by git), and `./gradlew :app:assembleRelease`:

```
storeFile=/Users/NAME/bolkhata.jks
storePassword=...
keyAlias=bolkhata
keyPassword=...
```

Tested on an emulator with the release APK signed with a test key: a fresh install, both downloads, then in airplane
mode the permission, a spoken entry, a balance question, a sentence that needs the language model, export, deletion of
everything and import.

## Owner must test on a real phone

- M2: a large download with the screen off, over the owner's own Wi-Fi and mobile data. Some phone makers stop
  background work.
- M3: Bangla recognition in airplane mode, in a real shop with noise, by several speakers. Only a synthetic voice has
  been tried so far. Check names, amounts, and whether the first word is kept.
- M4: GPU and CPU loading, speed, memory and accuracy of each LLM. Open "BolKhata check" in a debug build; it reports
  these sentences for the largest installed model. Then speak entries and check the card.
  On an emulator a few sentences were garbled while the computer was overloaded, so also try the first sentence after
  opening the app, while the language model is still loading.
- M5: the whole flow in airplane mode with the signed release APK, a real incoming call while speaking, and TalkBack.
  On the emulator the first word of the very first sentence after installing was once lost (করিম ভাই became ভাই).
