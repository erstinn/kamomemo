#!/usr/bin/env python3
"""Downloads the real pictures of the benchmark: python3 tools/benchmark/fetch_real.py

They belong to others, so only their addresses, their checksums and the text on them are kept here.
"""
import hashlib
import json
import sys
import time
import urllib.request
from pathlib import Path

folder = Path(__file__).resolve().parents[2] / "benchmark"


def download(address, tries=3):
    try:
        with urllib.request.urlopen(address, timeout=60) as response:
            return response.read()
    except OSError:
        if tries == 1:
            raise
        time.sleep(5)
        return download(address, tries - 1)


for name in "real", "photos":
    for page in json.loads((folder / name / "truth.json").read_text()):
        file = folder / name / page["file"]
        if not file.exists():
            file.write_bytes(download(page["source"]))
        if hashlib.sha256(file.read_bytes()).hexdigest() != page["sha256"]:
            sys.exit(f"{file} is not the picture that was transcribed")
    print("The pictures are in", folder / name)
