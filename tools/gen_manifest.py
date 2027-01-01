#!/usr/bin/env python3
"""Writes app/src/main/assets/models.json from Hugging Face metadata. Run by a developer, never by the app.

Pins each repository's current commit. Uses no token and fails if any file needs a login.
"""
import json
import pathlib
import struct
import urllib.request

HUB = "https://huggingface.co"
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/models.json"

# id, type, title, repository, path, minimum RAM in GB
MODELS = [
    ("asr-bn", "asr", "বাংলা ভয়েস", "TelegramMessenger/TinyASR", "models/bn.tzf.gz", 3),
    ("vad", "vad", "কথা শনাক্তকরণ", "TelegramMessenger/TinyASR", "models/silero_vad.onnx.gz", 3),
    ("llm-light", "llm", "Qwen3 0.6B", "litert-community/Qwen3-0.6B-int4",
     "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm", 4),
    ("llm-mid", "llm", "Qwen2.5 1.5B", "litert-community/Qwen2.5-1.5B-Instruct",
     "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm", 6),
    ("llm-best", "llm", "Gemma 4 E2B", "litert-community/gemma-4-E2B-it-litert-lm", "gemma-4-E2B-it.litertlm", 8),
]
LICENSES = {"apache-2.0": "Apache-2.0"}


def get(url, **headers):
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=30) as response:
        return response.status, response.read()


def entry(id_, type_, title, repo, path, ram):
    info = json.loads(get(f"{HUB}/api/models/{repo}")[1])
    if info["gated"] or info["private"]:
        raise SystemExit(f"{repo} needs a login")
    commit = info["sha"]
    folder = path.rpartition("/")[0]
    tree = json.loads(get(f"{HUB}/api/models/{repo}/tree/{commit}/{folder}")[1])
    file = next((f for f in tree if f["path"] == path), None)
    if file is None or "lfs" not in file:
        raise SystemExit(f"{repo}/{path} is missing or has no LFS hash")
    url = f"{HUB}/{repo}/resolve/{commit}/{path}"
    # Proves that the file downloads without a login and in ranges. A gzip file ends with its unpacked size.
    status, tail = get(url, Range="bytes=-4")
    if status != 206 or len(tail) != 4:
        raise SystemExit(f"{url} does not support ranges")
    gzip = path.endswith(".gz")
    return {
        "id": id_, "type": type_, "title": title, "url": url, "mirrorUrl": None,
        "compressed": "gzip" if gzip else None,
        "sizeBytes": file["size"], "unpackedBytes": struct.unpack("<I", tail)[0] if gzip else file["size"],
        "sha256": file["lfs"]["oid"], "minRamGB": ram, "license": LICENSES[info["cardData"]["license"]],
    }


if __name__ == "__main__":
    manifest = {"schema": 1, "models": [entry(*model) for model in MODELS]}
    OUT.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {OUT}")
