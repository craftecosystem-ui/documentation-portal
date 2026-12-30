import argparse
import csv
import io
import json
import struct
import tarfile
import urllib.request
import wave
from pathlib import Path

REVISION = "70bb2e84b976b7e960aa89f1c648e09c59f894dd"
BASE = f"https://huggingface.co/datasets/google/fleurs/resolve/{REVISION}/data"


def opened(url):
    return urllib.request.urlopen(
        urllib.request.Request(url, headers={"User-Agent": "speech-check"}), timeout=60
    )


def chunks(data):
    at = 12
    while at + 8 <= len(data):
        size = struct.unpack_from("<I", data, at + 4)[0]
        yield data[at : at + 4], data[at + 8 : at + 8 + size]
        at += 8 + size + size % 2


def samples(data):
    parts = dict(chunks(data))
    kind, channels, rate = struct.unpack_from("<HHI", parts[b"fmt "])
    bits = struct.unpack_from("<H", parts[b"fmt "], 14)[0]
    if channels != 1 or rate != 16000:
        raise SystemExit(f"a clip has {channels} channels at {rate} Hz")
    if kind == 1 and bits == 16:
        return parts[b"data"]
    if kind == 3 and bits == 32:
        count = len(parts[b"data"]) // 4
        values = struct.unpack(f"<{count}f", parts[b"data"][: count * 4])
        return struct.pack(
            f"<{count}h", *(max(-32768, min(32767, round(v * 32768))) for v in values)
        )
    raise SystemExit(f"a clip has format {kind} with {bits} bits")


def spoken(language, split):
    with opened(f"{BASE}/{language}/{split}.tsv") as response:
        rows = csv.reader(
            io.TextIOWrapper(response, "utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE
        )
        return {row[1]: row[2] for row in rows if len(row) > 2}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("out", type=Path)
    parser.add_argument("wanted", nargs="+", help="language:count, such as hi_in:3")
    parser.add_argument("--split", default="dev")
    options = parser.parse_args()
    options.out.mkdir(parents=True, exist_ok=True)
    listed = []
    for item in options.wanted:
        language, count = item.split(":")
        texts = spoken(language, options.split)
        taken = 0
        with (
            opened(f"{BASE}/{language}/audio/{options.split}.tar.gz") as response,
            tarfile.open(fileobj=response, mode="r|gz") as archive,
        ):
            for member in archive:
                if not member.isfile() or not member.name.endswith(".wav"):
                    continue
                taken += 1
                name = f"{language}-{taken}.wav"
                pcm = samples(archive.extractfile(member).read())
                with wave.open(str(options.out / name), "wb") as clip:
                    clip.setnchannels(1)
                    clip.setsampwidth(2)
                    clip.setframerate(16000)
                    clip.writeframes(pcm)
                source = member.name.rsplit("/", 1)[-1]
                listed.append(
                    {"file": name, "source": source, "text": texts.get(source, "")}
                )
                if taken == int(count):
                    break
    (options.out / "clips.json").write_text(
        json.dumps(listed, ensure_ascii=False, indent=1), encoding="utf-8"
    )
    for clip in listed:
        print(clip["file"], clip["source"], clip["text"])


if __name__ == "__main__":
    main()
