#!/usr/bin/env python3
"""Downloads the real pictures of the benchmark: python3 tools/benchmark/fetch_real.py

They belong to others, so only their addresses, at a fixed version, and the text on them are kept here.
"""
import hashlib
import json
import sys
import urllib.request
from pathlib import Path

folder = Path(__file__).resolve().parents[2] / "benchmark/real"
for page in json.loads((folder / "truth.json").read_text()):
    file = folder / page["file"]
    if not file.exists():
        with urllib.request.urlopen(page["source"]) as response:
            file.write_bytes(response.read())
    if hashlib.sha256(file.read_bytes()).hexdigest() != page["sha256"]:
        sys.exit(f"{file} is not the picture that was transcribed")
print("The real pictures are in", folder)
