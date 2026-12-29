#!/usr/bin/env python3
"""Builds app/src/main/assets/jmdict.bin, the gzipped SQLite dictionary the app ships.

Sources (see the About screen for the licences):
  * JMdict, through the jmdict-simplified JSON release (EDRDG licence, CC BY-SA 4.0)
  * Jonathan Waller's JLPT lists (CC BY), with the JMdict entry IDs added by Stephen Kraus
    (yomitan-jlpt-vocab, CC BY-SA 4.0)

To update: change JMDICT_RELEASE and JMDICT_SHA256, then run
    python3 tools/build_dictionary.py
Needs only the Python standard library. Downloads are cached in build/dictionary.
"""

import csv
import gzip
import hashlib
import io
import json
import sqlite3
import sys
import tarfile
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / "build" / "dictionary"
OUTPUT = ROOT / "app" / "src" / "main" / "assets" / "jmdict.bin"

JMDICT_RELEASE = "3.6.2+20261228215504"
JMDICT_SHA256 = "d2f07cd5df3115ebdf93475378f1495e55eb514bee869c2ffabb14315eb2301b"
JLPT_COMMIT = "b062d4e38c4bdd0950ae1d4ec55f04b176182e03"
JLPT_SHA256 = {
    "n1.csv": "7a58f0584e9ec2b0299ccb9b109f3bd03e08b90d129a714307c0a1cb72f07b32",
    "n2.csv": "42a4413326e857d701dc9659b2711637ab612304a339fe0d09f4f0f042d3a214",
    "n3.csv": "bd4d68c59cfee861351e1bdf9d99818e434392201eabbed4d3657225fe53a3ac",
    "n4.csv": "a14dcc7fdc02259b22331a486c6ff66df74c16472c8aeb5a0ebe7e5fa8ee8eb4",
    "n5.csv": "07dc6f197b51cc076c65c3c9f23218d10c2b67f76545f5c1c4d9e3750495533a",
}

# Increase when the tables change, and change Dictionary.SCHEMA_VERSION with it.
SCHEMA_VERSION = 1

# Separators inside a column. None of them can occur in the source text.
RECORD, FIELD, ITEM = "\x1e", "\x1f", "\x1d"

SEARCH_ONLY = {"sK", "sk"}
UNUSUAL = {"iK", "ik", "io", "oK", "ok", "rK", "rk"}


def fetch(url, name, sha256):
    path = CACHE / name
    if not path.exists():
        print(f"Downloading {url}")
        CACHE.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(url, timeout=120) as response:
            path.write_bytes(response.read())
    data = path.read_bytes()
    actual = hashlib.sha256(data).hexdigest()
    if actual != sha256:
        sys.exit(f"{path} has SHA-256 {actual}, expected {sha256}. Delete it and try again.")
    return data


def load_jmdict():
    tag = urllib.parse.quote(JMDICT_RELEASE)
    name = f"jmdict-eng-{JMDICT_RELEASE}.json.tgz"
    url = f"https://github.com/scriptin/jmdict-simplified/releases/download/{tag}/{urllib.parse.quote(name)}"
    with tarfile.open(fileobj=io.BytesIO(fetch(url, name, JMDICT_SHA256))) as archive:
        member = next(m for m in archive.getmembers() if m.name.endswith(".json"))
        return json.load(archive.extractfile(member))


def load_jlpt():
    """Rows of (level, JMdict ID, kanji, kana)."""
    rows = []
    for name, sha256 in JLPT_SHA256.items():
        url = f"https://raw.githubusercontent.com/stephenmk/yomitan-jlpt-vocab/{JLPT_COMMIT}/original_data/{name}"
        text = fetch(url, f"jlpt-{name}", sha256).decode("utf-8")
        for row in csv.DictReader(io.StringIO(text)):
            rows.append((int(name[1]), row["jmdict_seq"].strip(), row["kanji"].strip(), row["kana"].strip()))
    return rows


def flags(form):
    tags = set(form["tags"])
    return (
        ("c" if form["common"] else "")
        + ("s" if tags & SEARCH_ONLY else "")
        + ("u" if tags & UNUSUAL else "")
    )


def items(values):
    return "" if values == ["*"] else ITEM.join(values)


def encode_sense(sense):
    return FIELD.join([
        ITEM.join(sense["partOfSpeech"]),
        ITEM.join(sense["misc"]),
        ITEM.join(sense["field"]),
        ITEM.join(sense["info"]),
        items(sense["appliesToKanji"]),
        items(sense["appliesToKana"]),
        ITEM.join(gloss["text"] for gloss in sense["gloss"]),
    ])


def main():
    jmdict = load_jmdict()
    words = jmdict["words"]
    ids = {word["id"] for word in words}
    by_form = {}
    for word in words:
        kana = {k["text"] for k in word["kana"]}
        for kanji in [k["text"] for k in word["kanji"]] or [""]:
            for reading in kana:
                by_form.setdefault((kanji, reading), []).append(word["id"])

    levels, unmatched = {}, []
    for level, seq, kanji, kana in load_jlpt():
        if seq not in ids:
            matches = by_form.get((kanji, kana), [])
            if len(matches) != 1:
                unmatched.append((level, seq, kanji, kana))
                continue
            seq = matches[0]
        # A word on two lists counts as the easier one.
        levels[seq] = max(level, levels.get(seq, 0))

    database = CACHE / "jmdict.db"
    CACHE.mkdir(parents=True, exist_ok=True)
    database.unlink(missing_ok=True)
    db = sqlite3.connect(database)
    db.executescript(
        """
        PRAGMA page_size = 4096;
        PRAGMA journal_mode = OFF;
        CREATE TABLE meta (name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
        CREATE TABLE entry (
            id INTEGER PRIMARY KEY,
            jlpt INTEGER,          -- 5 (easiest) to 1, or NULL when the word is not on a list
            kanji TEXT NOT NULL,   -- records of: text, flags
            kana TEXT NOT NULL,    -- records of: text, flags, the kanji it applies to
            senses TEXT NOT NULL   -- records of: pos, misc, field, info, kanji, kana, glosses
        );
        CREATE TABLE form (
            text TEXT NOT NULL,
            entry_id INTEGER NOT NULL,
            is_kana INTEGER NOT NULL,
            PRIMARY KEY (text, entry_id)
        ) WITHOUT ROWID;
        """
    )
    for word in words:
        entry_id = int(word["id"])
        kanji = RECORD.join(FIELD.join([k["text"], flags(k)]) for k in word["kanji"])
        kana = RECORD.join(FIELD.join([k["text"], flags(k), items(k["appliesToKanji"])]) for k in word["kana"])
        senses = RECORD.join(encode_sense(s) for s in word["sense"])
        db.execute("INSERT INTO entry VALUES (?, ?, ?, ?, ?)", (entry_id, levels.get(word["id"]), kanji, kana, senses))
        forms = {k["text"]: 1 for k in word["kana"]} | {k["text"]: 0 for k in word["kanji"]}
        db.executemany("INSERT INTO form VALUES (?, ?, ?)", [(t, entry_id, is_kana) for t, is_kana in forms.items()])

    db.executemany("INSERT INTO meta VALUES (?, ?)", [
        ("schema", str(SCHEMA_VERSION)),
        ("jmdict_date", jmdict["dictDate"]),
        ("entries", str(len(words))),
    ])
    db.execute(f"PRAGMA user_version = {SCHEMA_VERSION}")
    db.commit()
    db.execute("VACUUM")
    db.close()

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    raw = database.read_bytes()
    # mtime=0 so that the same sources always give the same file.
    OUTPUT.write_bytes(gzip.compress(raw, 9, mtime=0))
    print(f"{len(words)} entries, {len(levels)} with a JLPT level, {len(unmatched)} JLPT rows without an entry")
    for row in unmatched:
        print("  no entry:", *row)
    print(f"{OUTPUT.relative_to(ROOT)}: {OUTPUT.stat().st_size / 1e6:.1f} MB ({len(raw) / 1e6:.1f} MB unpacked)")


if __name__ == "__main__":
    main()
