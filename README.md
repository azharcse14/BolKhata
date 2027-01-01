<p align="center"><img src="docs/media/banner.svg" alt="বলখাতা (BolKhata): a spoken sentence becomes a line in a ledger" width="100%"></p>

<p align="center">
<a href="#run">Run</a> ·
<a href="#what-you-can-say">What you can say</a> ·
<a href="#gallery">Gallery</a> ·
<a href="#models">Models</a> ·
<a href="#privacy">Privacy</a> ·
<a href="#development">Development</a> ·
<a href="#credits">Credits</a>
</p>

**বলখাতা (BolKhata)** is an Android app that keeps a small shop's accounts by voice, in Bangla. Say who took goods on credit, who paid, and what you spent or sold. Everything runs on the phone, without internet, once the models are downloaded.

<p align="center"><img src="docs/media/demo.webp" alt="Saying that Karim Bhai took 500 taka on credit, confirming the card, then asking how much he owes" width="300"></p>

> [!NOTE]
> Version 1 has been tested on an emulator with a synthetic voice. Tests on real phones, with real speakers and shop noise, are still to come.

## Run

You need Java 21, the Android SDK, and a phone with Android 11 or later and a 64-bit ARM processor.

```sh
git clone https://github.com/azharcse14/BolKhata.git
cd BolKhata
./gradlew :app:installDebug
```

On the first start, download **বাংলা ভয়েস** (38 MB) for voice input. A language model is optional. You can also skip both and write by hand.

## What you can say

Tap the microphone and say one sentence. A card shows what was understood, and nothing is saved until you tap **ঠিক আছে**.

<details open>
<summary><b>বাকি দিলাম</b>: credit given</summary>
<br>

> করিম ভাই ৫০০ টাকা বাকি নিল

Everything on the card can be changed. If a name or an amount was not heard, its field stays empty for you to fill in.

<img src="docs/media/card.jpg" alt="The card to confirm an entry" width="300">

</details>

<details>
<summary><b>বাকি আদায়</b>: payment received</summary>
<br>

> রহিম আড়াই শো টাকা শোধ করল

Amounts can be spoken the usual way: আড়াই শো is 250, দেড় হাজার is 1,500, and পৌনে দুই শো is 175.

</details>

<details>
<summary><b>খরচ</b> and <b>বিক্রি</b>: expenses and sales</summary>
<br>

> রিকশা ভাড়া ৬০ টাকা খরচ

> আজ দেড় হাজার টাকার বিক্রি

The home screen adds up today's credit, payments, expenses and sales.

<img src="docs/media/home.jpg" alt="The home screen with today's totals" width="300">

</details>

<details>
<summary><b>বাকি কত?</b>: ask for a balance</summary>
<br>

> করিম ভাইয়ের বাকি কত

<img src="docs/media/ask.jpg" alt="The answer: Karim Bhai owes 750 taka" width="300">

</details>

## Gallery

Click a picture to see it full size.

<table>
<tr><td width="25%" align="center"><a href="docs/media/khata.jpg"><img src="docs/media/khata.jpg" alt="Everyone who owes money"></a><br>Khata</td><td width="25%" align="center"><a href="docs/media/hist.jpg"><img src="docs/media/hist.jpg" alt="One person's entries"></a><br>One person</td><td width="25%" align="center"><a href="docs/media/settings.jpg"><img src="docs/media/settings.jpg" alt="Settings: models, export, import"></a><br>Settings</td><td width="25%" align="center"><a href="docs/media/dark.jpg"><img src="docs/media/dark.jpg" alt="Dark mode"></a><br>Dark mode</td></tr>
</table>

## Models

| Model | What it does | Download | Phone memory |
|---|---|---|---|
| বাংলা ভয়েস (TinyASR, Silero VAD) | Turns speech into text | 38 MB | 3 GB |
| Qwen2.5 1.5B | Understands freer sentences | 1.6 GB | 6 GB |
| Gemma 4 E2B | Understands freer sentences | 2.5 GB | 8 GB |

Common sentences are understood by keyword rules, at once and without a language model. The language model is asked only when the rules are not enough, and it never does arithmetic: it picks from amounts that the app has already worked out.

## Privacy

- No account, no server, no ads and no analytics. The internet is used only to download models.
- Sound is never stored. The recognized sentence is kept with its entry on the phone.
- Export saves all entries to a JSON file. The file is not encrypted, so keep it somewhere safe.
- Android's own backup, if it is on, includes the accounts but not the models.

## Development

```sh
./gradlew build
```

- `app/`: screens, settings and the confirm card.
- `core/`
  - `speech/`: microphone and speech recognition.
  - `reply/`: the language model.
  - `session/`: the steps from listening to saving.
  - `models/`: downloads, checks and resumes models.
- `feature/ledger/`: the accounts, Bangla amounts, and what a sentence means.
- `tools/`: scripts that build TinyASR and the model list. You don't need them to build the app.

Debug builds also install **BolKhata check**, which tries sample sentences on the language model and shows the accuracy and time.

[SPEC.md](SPEC.md) says what the app should do. [DECISIONS.md](DECISIONS.md) says why it is built this way, with measurements, and how to sign a release.

## Credits

Speech recognition by [TinyASR](https://github.com/dkaraush/tinyasr), language models run by [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM). The licenses of everything in the app are under **সেটিংস → ওপেন সোর্স লাইসেন্স**.
