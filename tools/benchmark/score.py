#!/usr/bin/env python3
"""Compares what was recognised with what is really on the pictures.

    python3 tools/benchmark/score.py benchmark/test before.json after.json

A result file is a list of {"file", "text", "millis", "peakMb"}; the text has one paragraph per line, as the
app stores it. Needs: pip install rapidfuzz numpy
"""
import json
import re
import sys
import unicodedata
from collections import defaultdict
from pathlib import Path

import numpy as np
from rapidfuzz.distance import Levenshtein

CLOSING = "」』）)】〕〉》”\"’"
QUOTATIVE = re.compile(r"と|って|という|、|の(?=[一-龯])|など|に|を|は|が")


def normal(text):
    """Leaves only differences a reader would call a mistake: not the width of a character, nor spaces."""
    text = unicodedata.normalize("NFKC", text)
    # Printed the same, or nearly so, and recognisers choose either.
    text = re.sub(r"[‐‑–—―─ー−-]+", "ー", text)
    text = re.sub(r"[.・･]{2,}|…+", "…", text)
    text = text.translate(str.maketrans("〜~,.:;“”〝〟`´〇◯•●", "～～、。:;\"\"\"\"''○○・・"))
    return re.sub(r"\s+", "", text)


def sentences(text):
    """The same rules as SentenceSplitter.kt."""
    found = []
    for paragraph in text.split("\n"):
        start = i = 0
        while i < len(paragraph):
            if not terminator(paragraph, i):
                i += 1
                continue
            end = i + 1
            while end < len(paragraph) and (terminator(paragraph, end) or paragraph[end] in CLOSING):
                end += 1
            i = end
            if paragraph[end - 1] in CLOSING and QUOTATIVE.match(paragraph, end):
                continue
            found.append(paragraph[start:end])
            start = end
        found.append(paragraph[start:])
    return [s for s in map(normal, found) if any(c.isalnum() for c in s)]


def terminator(text, i):
    if text[i] in "。！？｡":
        return True
    return text[i] in "!?" and not (i + 1 < len(text) and text[i + 1].isascii() and text[i + 1].isalnum())


def pieces(text, size=8):
    """The text cut into short runs that are looked for in the result, to see in which order they come."""
    runs = []
    for paragraph in text.split("\n"):
        p = normal(paragraph)
        runs += [p[i : i + size] for i in range(0, max(len(p) - size // 2, 1), size)]
    return [r for r in runs if len(r) >= 2]


def place(piece, text):
    """Where [piece] is in [text], with at most a third of it wrong. None when it is missing."""
    exact = text.find(piece)
    if exact >= 0:
        return exact
    limit = len(piece) // 3
    best = None
    for i in range(max(len(text) - len(piece) + 1, 0)):
        d = Levenshtein.distance(piece, text[i : i + len(piece)], score_cutoff=limit)
        if d <= limit and (best is None or d < best[0]):
            best = (d, i)
    return best and best[1]


def misread(truth, got):
    """How many characters are missing or wrong if the paragraphs may come in any order."""
    letters = np.array([ord(c) for c in got] or [0])
    steps = np.arange(len(letters) + 1)
    total = 0
    for paragraph in filter(None, map(normal, truth.split("\n"))):
        # The fewest edits between the paragraph and any stretch of what was read.
        row = np.zeros_like(steps)
        for c in paragraph:
            changed = np.minimum(row[:-1] + (letters != ord(c)), row[1:] + 1)
            row = np.minimum.accumulate(np.concatenate([[row[0] + 1], changed]) - steps) + steps
        total += min(int(row.min()), len(paragraph))
    return total


def score(truth, result):
    want, got = normal(truth), normal(result)
    edits = Levenshtein.editops(want, got)
    # Order aside: every piece matched where it is found, so a column read out of turn is not counted as wrong.
    runs = pieces(truth)
    places = [place(r, got) for r in runs]
    there = [p for p in places if p is not None]
    pairs = list(zip(there, there[1:]))
    expected, found = sentences(truth), sentences(result)
    return dict(
        chars=len(want),
        errors=min(len(edits), 10**9),
        missing=sum(e.tag == "delete" for e in edits),
        wrong=sum(e.tag == "replace" for e in edits),
        extra=sum(e.tag == "insert" for e in edits),
        misread=misread(truth, got),
        pieces=len(runs),
        pieces_found=len(there),
        pairs=max(len(runs) - 1, 0),
        pairs_ordered=sum(a < b for a, b in pairs),
        sentences=len(expected),
        sentences_exact=sum(s in found for s in expected),
        sentences_close=sum(any(Levenshtein.normalized_distance(s, f) <= .1 for f in found) for s in expected),
        # Most recognisers leave it to others to put the lines of a sentence together.
        sentences_unbroken=sum(s in got for s in expected),
    )


def load(path):
    return {r["file"]: r for r in json.loads(Path(path).read_text())}


def main():
    truth = json.loads((Path(sys.argv[1]) / "truth.json").read_text())
    names = [a for a in sys.argv[2:] if not a.startswith("--")]
    each = "--each" in sys.argv
    runs = [load(p) for p in names]
    columns = [Path(p).stem for p in names]

    rows = []
    totals = [defaultdict(lambda: defaultdict(float)) for _ in runs]
    for page in truth:
        cells = []
        for i, run in enumerate(runs):
            r = run.get(page["file"])
            if r is None:
                cells.append(None)
                continue
            s = score(page["text"], r["text"])
            # A page can have more errors than characters; it still counts as one page read entirely wrong.
            s["cer_page"] = min(1, s["errors"] / s["chars"])
            for group in (page["category"], "direction " + page["direction"], "kind " + page["kind"], "all"):
                t = totals[i][group]
                for k, v in s.items():
                    t[k] += v
                t["pages"] += 1
                t["millis"] += r.get("millis", 0)
                t["peakMb"] = max(t["peakMb"], r.get("peakMb", 0))
            cells.append(s)
        rows.append((page["file"], cells))

    if each:
        print("| Picture | " + " | ".join(columns) + " |\n|---|" + "---:|" * len(columns))
        for name, cells in rows:
            print(f"| {name} | " + " | ".join("–" if c is None else f"{100 * c['errors'] / c['chars']:.1f}" for c in cells) + " |")
        print()

    measures = [
        ("CER %", lambda t: 100 * t["errors"] / t["chars"]),
        ("Missing %", lambda t: 100 * t["missing"] / t["chars"]),
        ("Wrong %", lambda t: 100 * t["wrong"] / t["chars"]),
        ("Extra %", lambda t: 100 * t["extra"] / t["chars"]),
        ("Misread, order aside %", lambda t: 100 * t["misread"] / t["chars"]),
        ("Text found %", lambda t: 100 * t["pieces_found"] / t["pieces"]),
        ("In order %", lambda t: 100 * t["pairs_ordered"] / max(t["pairs"], 1)),
        ("Sentences exact %", lambda t: 100 * t["sentences_exact"] / t["sentences"]),
        ("Sentences ≤10% off %", lambda t: 100 * t["sentences_close"] / t["sentences"]),
        ("Sentences exact, line breaks aside %", lambda t: 100 * t["sentences_unbroken"] / t["sentences"]),
        ("ms per picture", lambda t: t["millis"] / t["pages"]),
        ("Peak MB", lambda t: t["peakMb"]),
    ]
    print("| All pictures | " + " | ".join(columns) + " |\n|---|" + "---:|" * len(columns))
    for label, f in measures:
        print(f"| {label} | " + " | ".join(f"{f(t['all']):.1f}" if t["all"]["pages"] else "–" for t in totals) + " |")
    groups = dict.fromkeys(g for t in totals for g in t)
    for label, f in (m for m in measures if m[0] in ("CER %", "Misread, order aside %")):
        print(f"\n| {label} | pictures | " + " | ".join(columns) + " |\n|---|---:|" + "---:|" * len(columns))
        for group in sorted(groups, key=lambda g: (g == "all", g.startswith(("direction", "kind")), g)):
            n = int(max(t[group]["pages"] for t in totals))
            print(f"| {group} | {n} | " + " | ".join(f"{f(t[group]):.1f}" if t[group]["pages"] else "–" for t in totals) + " |")


if __name__ == "__main__":
    main()
