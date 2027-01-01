# BolKhata (বলখাতা): Build Spec

Native Android voice ledger. The user says "করিম ভাই ৫০০ টাকা বাকি নিল"; the app transcribes it on device, a local LLM extracts structured data, the user confirms, and it is saved.

## 0. Working rules
1. Work milestone by milestone (section 10). Do not start the next until acceptance passes. Commit after each.
2. Items marked VERIFY are unconfirmed. Read the library's current README/source before coding. Never invent an API.
3. No backend, login, analytics, or ads. Network is used only to download models.
4. Never let the LLM do arithmetic or write to the database directly.
5. If a dependency does not work, record it in `DECISIONS.md` and use the fallback named here.
6. Emulators cannot prove speech or LLM performance. List what the owner must test on a real phone.

## 1. Stack
- Kotlin, Jetpack Compose, Material 3, coroutines/Flow, MVVM, manual DI
- Room, DataStore, WorkManager, OkHttp, kotlinx.serialization
- minSdk 30, ABI arm64-v8a, latest stable targetSdk
- Package: `com.bolkhata.app`
- LLM: `com.google.ai.edge.litertlm:litertlm-android` (pin an exact version, not `latest.release`)
- ASR: TinyASR (Apache 2.0)
  - Upstream: https://github.com/dkaraush/tinyasr
  - Wrapper: https://github.com/saitawngpha/TinyASRAndroid (Kotlin AAR). VERIFY license, version, API.
  - Fallback: build upstream with cargo-ndk using `--features c-api` and write a JNI layer over `include/tinyasr.h`.

## 2. Modules
```
:app            Compose UI, navigation, DI
:core:models    manifest, download, verification, storage
:core:speech    SpeechEngine + TinyASR implementation
:core:reply     ReplyEngine + LiteRT-LM implementation
:core:session   VoiceSession state machine
:feature:ledger Room, parser, extraction, balances
```
`:core:*` must not depend on `:app` or `:feature:*`; they will be reused in other projects.

## 3. Core contracts
```kotlin
sealed interface SpeechEvent {
  data class Partial(val text: String) : SpeechEvent
  data class Final(val text: String) : SpeechEvent
  data class Error(val cause: Throwable) : SpeechEvent
}
interface SpeechEngine {
  suspend fun load(modelPath: String, vadPath: String, language: String)
  fun listen(): Flow<SpeechEvent>
  suspend fun stop()
  fun close()
}

data class ReplyConfig(val system: String, val temperature: Double, val topK: Int, val topP: Double)
interface ReplyEngine {
  suspend fun load(modelPath: String)
  fun generate(prompt: String, config: ReplyConfig): Flow<String>
  fun close()
}

sealed interface ModelState {
  data object NotInstalled : ModelState
  data class Downloading(val bytes: Long, val total: Long) : ModelState
  data object Verifying : ModelState
  data class Installed(val path: String) : ModelState
  data class Failed(val reason: String) : ModelState
}
interface ModelManager {
  val catalog: List<ModelSpec>
  fun state(id: String): Flow<ModelState>
  fun recommend(): ModelSpec?
  suspend fun download(id: String, wifiOnly: Boolean)
  suspend fun cancel(id: String)
  suspend fun delete(id: String)
  suspend fun importFromFile(id: String, uri: Uri)
}
```
VoiceSession states: `Idle -> Listening -> Thinking -> Confirming -> Saved -> Idle`, plus `Error`. Every state except Idle can be cancelled.

### Engine notes
- Audio: 16 kHz, mono, float samples in [-1, 1].
- TinyASR takes exactly one language per recognition. Use `bn`.
- LiteRT-LM: `Engine(EngineConfig(modelPath, backend, cacheDir))`, `engine.initialize()`, `engine.createConversation(config)`, `conversation.sendMessageAsync(text)` returning a Flow. Initialization can take about 10 s: run off the main thread and show a loading state.
- Try GPU, then fall back to CPU. Remember the working backend per model.
- GPU needs `<uses-native-library android:name="libOpenCL.so" android:required="false"/>` and the same for `libvndksupport.so` inside `<application>`.
- Use a fresh conversation for every extraction. Close the engine on memory pressure and after 2 minutes idle.

## 4. Models
Bundle `assets/models.json`:
```json
{
  "schema": 1,
  "models": [{
    "id": "asr-bn", "type": "asr", "title": "বাংলা ভয়েস",
    "url": "https://huggingface.co/<repo>/resolve/<commit>/<path>",
    "mirrorUrl": null, "compressed": "gzip",
    "sizeBytes": 0, "sha256": "", "minRamGB": 3, "license": "Apache-2.0"
  }]
}
```

| id | Hugging Face repo | File | Approx. size | Min RAM |
|---|---|---|---|---|
| asr-bn | TelegramMessenger/TinyASR | Bengali pack in `models/`, `.tzf.gz` (VERIFY name) | 34 MiB | 3 GB |
| vad | TelegramMessenger/TinyASR | `models/silero_vad.onnx.gz` | small | 3 GB |
| llm-light | litert-community/Qwen3-0.6B-int4 | `qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm` | VERIFY | 4 GB |
| llm-mid | litert-community/Qwen2.5-1.5B-Instruct | q8 `.litertlm` with ekv4096 (VERIFY name) | 1.6 GB | 6 GB |
| llm-best | litert-community/gemma-4-E2B-it-litert-lm | `gemma-4-E2B-it.litertlm` | 2.6 GB | 8 GB |

RAM limits are starting guesses; keep them in the manifest so they are easy to tune.

Write `tools/gen_manifest.py`, run by the developer only. It reads the Hugging Face API tree for each repo, pins the current commit, and fills size and SHA-256 from LFS metadata. It must fail if a file needs login. Never ship a token.

### Download behaviour
1. Ask consent first: name, size, free space, license, Wi-Fi only toggle (default on).
2. WorkManager foreground work with a progress notification. Resume with HTTP Range from a `.part` file.
3. Require free space of at least 1.2x the file size, plus the unpacked size for gzip.
4. Hash the downloaded file, compare, decompress if gzip, then rename atomically into `filesDir/models/`.
5. On hash mismatch delete and offer retry. If the primary URL fails, try `mirrorUrl`.
6. Download ASR and VAD first so voice input works while the LLM is downloading.
7. Exclude models from Auto Backup.

## 5. Ledger data
```
Person(id, name, normalizedName UNIQUE, createdAt)
Entry(id, type, personId?, amountPaisa: Long, note, transcript, createdAt, deletedAt?)
type = CREDIT_GIVEN | PAYMENT_RECEIVED | EXPENSE | INCOME
```
- Balance of a person = sum(CREDIT_GIVEN) - sum(PAYMENT_RECEIVED), computed in SQL.
- CREDIT_GIVEN and PAYMENT_RECEIVED require a person.
- Money is integer paisa. Never use floating point.
- Name normalization: NFC, trim, collapse spaces, drop trailing ভাই/আপা/চাচা/সাহেব for matching only. If several people are close matches, ask the user; never merge silently.

## 6. Extraction pipeline
1. Normalize the transcript.
2. `BanglaAmountParser` (pure Kotlin) finds all amounts.
3. The LLM returns JSON.
4. Validate, show the confirm card, save only on tap.

**Amount parser** supports Bengali and Latin digits, commas, number words 0-99, শ/শো/শত, হাজার, লাখ, কোটি, and:
দেড় হাজার = 1500, আড়াই শো = 250, সাড়ে তিন শো = 350, পৌনে দুই শো = 175.

**System prompt**
```
You extract one ledger entry from a Bangla sentence spoken by a shopkeeper.
Return only one JSON object, no other text:
{"intent":"add"|"query_balance"|"unknown","type":"CREDIT_GIVEN"|"PAYMENT_RECEIVED"|"EXPENSE"|"INCOME"|null,"person":string|null,"amount":number|null,"note":string|null}
CREDIT_GIVEN: a person took goods or money and will pay later (বাকি নিল).
PAYMENT_RECEIVED: a person paid back their due (বাকি শোধ করল, জমা দিল).
EXPENSE: the user spent money. INCOME: the user earned money or made a cash sale.
Copy the person's name exactly as spoken. Never guess; use null.
```
Add four few-shot examples, one per type. Temperature 0.1.

**Validation**
- Take the first balanced JSON object. On failure retry once, then use the rule-based parser.
- The LLM amount must equal one of the parser's amounts. If not, leave the field empty and highlight it.
- If the person string is not in the transcript, leave it empty.
- With no LLM installed, use the rule-based parser (keywords বাকি, শোধ, জমা, খরচ, বিক্রি) and the same card.

**Replies** are templates, not LLM text:
- Saved: `লিখে রাখলাম। {person}-এর মোট বাকি {balance} টাকা।`
- Balance: `{person}-এর কাছে বাকি আছে {balance} টাকা।`
- Unknown: `বুঝতে পারিনি। আরেকবার বলুন, অথবা হাতে লিখুন।`

## 7. Screens
1. **Setup:** device check, recommended model first, other models below, button `এখন নয়`.
2. **Home:** large mic button, live transcript, today's totals, recent entries.
3. **Confirm card:** editable type, person, amount, note. Buttons `ঠিক আছে`, `বাতিল`. Amount is the largest text.
4. **Khata:** people sorted by balance; tap for history. Delete is soft, with undo.
5. **Settings:** manage models, import a model file, export/import data, delete everything.

Bengali digits in UI, touch targets at least 48dp, TalkBack labels, dark mode. Strings in `values/` (Bangla) and `values-en/`.

## 8. Permissions and errors
- RECORD_AUDIO is requested on the first mic tap, with an explanation. If denied, manual entry still works.
- POST_NOTIFICATIONS is requested when a download starts. Also INTERNET and the foreground service permissions.
- Handle: no internet, low storage, corrupt file, engine load failure, out of memory (suggest a smaller model), silence, call interruption.
- Do not store audio. Never log transcripts in release builds.

## 9. Tests
Unit test the parser, JSON validator, name matching, balances, and session state machine with fake engines.

| Sentence | Expected |
|---|---|
| করিম ভাই ৫০০ টাকা বাকি নিল | CREDIT_GIVEN, করিম ভাই, 500 |
| রহিম আড়াই শো টাকা শোধ করল | PAYMENT_RECEIVED, রহিম, 250 |
| রিকশা ভাড়া ৬০ টাকা খরচ | EXPENSE, null, 60 |
| আজ দেড় হাজার টাকার বিক্রি | INCOME, null, 1500 |
| করিম ভাইয়ের বাকি কত | query_balance, করিম ভাই |
| আজকে অনেক গরম | unknown |

Add a debug-only screen that runs these through the real LLM and reports accuracy and time.

## 10. Milestones
| # | Build | Accept when |
|---|---|---|
| M0 | Project, modules, CI build, VERIFY items resolved in `DECISIONS.md` | `./gradlew build` passes |
| M1 | Ledger, parser, manual entry | All parser and balance tests pass |
| M2 | ModelManager and Setup screen | Download survives app kill and resumes; wrong hash is rejected |
| M3 | SpeechEngine | Live Bangla text on a real phone in airplane mode |
| M4 | ReplyEngine, extraction, confirm card | Test table passes on a device with at least one LLM |
| M5 | Error states, export/import, accessibility, release build | Full flow works offline; release APK installs |

Out of scope for v1: cloud sync, iOS, multiple users, TTS, invoices.
