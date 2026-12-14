"""Provision the offline Android voice at build time. No phone download is required."""
from hashlib import sha256
from pathlib import Path
import shutil
import tarfile
import urllib.request
import zipfile

root = Path(__file__).resolve().parents[1] / "voice-pack"
assets = root / "assets" / "zoey"
assets.mkdir(parents=True, exist_ok=True)
releases = "https://github.com/k2-fsa/sherpa-onnx/releases/download/"


def fetch(source, expected):
    output = root / source.split("/")[-1]
    if not output.exists() or sha256(output.read_bytes()).hexdigest() != expected:
        tmp = output.with_suffix(".pending")
        with urllib.request.urlopen(releases + source, timeout=120) as remote, tmp.open("wb") as f:
            shutil.copyfileobj(remote, f)
        if sha256(tmp.read_bytes()).hexdigest() != expected:
            raise ValueError(f"Wrong checksum for {source}")
        tmp.replace(output)
    return output


fetch("v1.12.30/sherpa-onnx-1.12.30.aar",
      "0a44f3aa516c31eb74cef0ea6bbacf76095434bf6c89be728226c7ecf550232f")
name = "kokoro-int8-multi-lang-v1_0"
archive = fetch(f"tts-models/{name}.tar.bz2",
                "72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653")
# Android resource packaging can discard files such as eSpeak's +voice variants.
# Store all phoneme data as a single archive, unpacked in private app storage.
with tarfile.open(archive) as tar, zipfile.ZipFile(assets / "phonemes.zip", "w", zipfile.ZIP_DEFLATED) as data:
    for entry in tar:
        if not entry.isfile():
            continue
        path = entry.name.removeprefix(name + "/")
        if path in ("model.int8.onnx", "tokens.txt", "voices.bin", "lexicon-us-en.txt", "LICENSE"):
            with tar.extractfile(entry) as src, (assets / path).open("wb") as dst:
                shutil.copyfileobj(src, dst)
        elif path.startswith("espeak-ng-data/"):
            data.writestr(path.removeprefix("espeak-ng-data/"), tar.extractfile(entry).read())
for item in ("model.int8.onnx", "tokens.txt", "voices.bin", "lexicon-us-en.txt", "LICENSE", "phonemes.zip"):
    if not (assets / item).stat().st_size:
        raise ValueError(f"Missing voice resource {item}")
print("Verified sherpa-onnx and packaged the offline Kokoro voice.")
