#!/usr/bin/env python3
"""Makes pages with tables, forms, receipts, boxes and columns for the OCR benchmark, and vertical ones with numbers.

    python3 tools/benchmark/make_layouts.py benchmark/layouts

The texts are put together at random from those of the dev set, so they make little sense. Every other page is
then made to look like a photograph. Needs the same as make_pages.py.
"""
import json
import os
import random
import re
import sys
from pathlib import Path

import cv2
import numpy as np
from playwright.sync_api import sync_playwright

from make_pages import fonts, photograph
from texts import TEXTS

SEED = 5
VOCABULARY = [("学校", "がっこう", "school"), ("先生", "せんせい", "teacher"), ("電車", "でんしゃ", "train"), ("果物", "くだもの", "fruit"),
              ("天気", "てんき", "weather"), ("約束", "やくそく", "promise"), ("準備", "じゅんび", "preparation"), ("経験", "けいけん", "experience"),
              ("旅行", "りょこう", "travel"), ("薬", "くすり", "medicine"), ("郵便局", "ゆうびんきょく", "post office"), ("運ぶ", "はこぶ", "to carry")]
GOODS = ["牛乳", "食パン", "たまご", "バナナ", "冷凍うどん", "ヨーグルト", "豚肉", "玉ねぎ", "オレンジジュース", "チョコレート", "洗剤", "歯ブラシ", "緑茶"]
LABELS = ["名称", "原材料名", "内容量", "賞味期限", "保存方法", "製造者", "使用方法", "お問い合わせ先", "開催日時", "会場", "参加費", "申込方法", "持ち物", "注意事項"]
TOTALS = [["小計", "¥3,280"], ["消費税", "¥262"], ["合計", "¥3,542"], ["お預り", "¥4,000"], ["お釣り", "¥458"]]


def flat(texts):
    if isinstance(texts, str):
        yield texts
    elif isinstance(texts, (list, tuple, dict)):
        for part in texts.values() if isinstance(texts, dict) else texts:
            yield from flat(part)


TEXT = re.sub("《[^》]*》|｜", "", "\n".join(flat(TEXTS["dev"])))
SENTENCES = sorted({s.strip("　 ") for s in re.findall("[^。\n「」]{12,60}。", TEXT)})
NOUNS = sorted(set(re.findall("[一-龯々]{2,4}", TEXT))) + sorted(set(re.findall("[ァ-ヴー]{3,6}", TEXT)))
PHRASES = re.findall("[ぁ-んァ-ヴー一-龯々、]{6,}", TEXT)

rnd = random.Random(SEED)


def noun():
    return rnd.choice(NOUNS)


def number():
    return f"{rnd.randint(1, 9999):,}"


def said(count=1):
    return "".join(rnd.sample(SENTENCES, count))


def times(least, most):
    return range(rnd.randint(least, most))


def paragraphs(texts):
    return "".join(f"<p>{text}</p>" for text in texts)


def table(rows, style=""):
    return f"<table style='{style}'>" + "".join("<tr>" + "".join(f"<td>{cell}</td>" for cell in row) + "</tr>" for row in rows) + "</table>"


# Each gives the style, the page and its texts in the order in which one reads them.

def grid():
    """With rules around every cell."""
    columns = rnd.randint(3, 5)
    rows = [[noun() for _ in range(columns)]] + [[noun()] + [rnd.choice([number, noun])() for _ in range(columns - 1)] for _ in times(4, 8)]
    before, after = said(), said()
    return "td{border:1px solid #333;padding:.3em .6em}tr:first-child{background:#dde6ee}", paragraphs([before]) + table(rows) + paragraphs([after]), [before, *flat(rows), after]


def lines():
    """With rules between the rows, and sentences in the cells."""
    rows = [[noun(), said(rnd.choice([1, 1, 2]))] for _ in times(4, 7)]
    before = said()
    return "td{border-top:1px solid #999;padding:.35em 0;vertical-align:top}td+td{padding-left:1.2em}", paragraphs([before]) + table(rows), [before, *flat(rows)]


def bare():
    """Without any rules."""
    rows = [[noun() + noun(), number() + rnd.choice("円個人回")] for _ in times(4, 8)]
    before, after = said(), said()
    return f"td{{padding:.1em 0}}td+td{{padding-left:{rnd.choice([2, 4, 7])}em}}", paragraphs([before]) + table(rows) + paragraphs([after]), [before, *flat(rows), after]


def receipt():
    rows = [[item, f"¥{rnd.randint(80, 1980):,}"] for item in rnd.sample(GOODS, rnd.randint(4, 8))]
    greeting = "ご来店ありがとうございます。"
    page = paragraphs([greeting]) + table(rows) + "<hr>" + table(TOTALS, "margin-left:20%;width:42%")
    return "table{width:62%}td+td{text-align:right}", page, [greeting, *flat(rows), *flat(TOTALS)]


def form():
    rows = [[label, said(rnd.choice([1, 1, 2, 3])) if rnd.random() < .7 else noun() + number()] for label in rnd.sample(LABELS, rnd.randint(4, 6))]
    return "td{border:1px solid #555;padding:.35em .6em}td:first-child{background:#e8e8e0;white-space:nowrap}", table(rows), list(flat(rows))


def words():
    """New words with their readings and what they mean."""
    rows = [list(word) for word in rnd.sample(VOCABULARY, rnd.randint(6, 10))]
    after = said()
    return f"td{{padding:.15em 2.2em .15em 0;border-bottom:{rnd.choice([0, 1])}px solid #bbb}}", "<h3>新しい言葉</h3>" + table(rows) + paragraphs([after]), ["新しい言葉", *flat(rows), after]


def figures():
    """Columns of numbers."""
    rows = [["", "人数", "給付金額", "合計"]] + [[noun(), str(rnd.randint(10, 999)), f"{rnd.randint(1000, 999999):,}", f"{rnd.randint(1000, 999999):,}"] for _ in times(5, 8)]
    before, after = said(), said()
    css = "td{border-left:1px solid #444;padding:.12em .5em;text-align:right}td:first-child{border-left:0;text-align:left}table{border-top:2px solid #333;border-bottom:2px solid #333}"
    return css, paragraphs([before]) + table(rows) + paragraphs([after]), [before, *filter(None, flat(rows)), after]


def columns():
    """No table: running text and what people say, in two columns."""
    texts = [said(rnd.randint(1, 3)) if rnd.random() < .6 else f"「{rnd.choice(SENTENCES)[:rnd.randint(6, 14)]}」" for _ in times(9, 13)]
    return ".c{column-count:2;column-gap:2.2em}p{margin:0;text-indent:1em}", f"<div class=c>{paragraphs(texts)}</div>", texts


def contents():
    """No table either: a numbered list in two columns."""
    texts = [f"{i + 1}. {noun()}{rnd.choice('のと')}{noun()}" for i in times(10, 14)]
    return ".c{column-count:2;column-gap:3em}p{margin:0}", f"<h3>もくじ</h3><div class=c>{paragraphs(texts)}</div>", ["もくじ", *texts]


def captions():
    """Text with notes in small print beside it."""
    texts, notes = [said(3) for _ in range(3)], [noun() + "の" + noun(), said(), noun() + "と" + noun()]
    page = f"<div class=a>{paragraphs(texts)}</div><div class=b>{paragraphs(notes)}</div>"
    return ".a{width:62%;float:left}.b{width:30%;float:right;font-size:80%}.b p{margin:0 0 2.6em}", page, texts + notes


def boxes():
    texts = [[noun() + "の" + noun(), said(), said()] for _ in range(rnd.choice([2, 4]))]
    page = "<div class=g>" + "".join(f"<div>{paragraphs(box)}</div>" for box in texts) + "</div>"
    return ".g{display:grid;grid-template-columns:1fr 1fr;gap:.7em}.g>div{border:2px solid #446;padding:.2em .7em}.g p{margin:.3em 0}", page, list(flat(texts))


def framed():
    """Two columns between the name of the chapter and the number of the page."""
    texts, chapter, page = [said(rnd.randint(1, 3)) for _ in range(6)], f"第{rnd.randint(1, 9)}章　{noun()}の{noun()}", str(rnd.randint(10, 300))
    css = ".c{column-count:2;column-gap:2.2em;margin-top:2.4em}p{margin:0;text-indent:1em}.h{font-size:80%;text-align:right}.f{font-size:80%;margin-top:1.6em}"
    return css, f"<div class=h>{chapter}</div><div class=c>{paragraphs(texts)}</div><div class=f>{page}</div>", [chapter, *texts, page]


def numbers():
    """Vertical text with numbers that stand upright, two or three digits side by side."""
    def two(least=10, most=99):
        return f"<{rnd.randint(least, most)}>"

    def one():
        return f"<{rnd.randint(1, 9)}>"

    kinds = [lambda: two() + "歳", lambda: two(10, 12) + "月" + two(10, 31) + "日", lambda: "平成" + two(10, 31) + "年", lambda: "第" + two() + "回", lambda: two() + "％",
             lambda: one() + "人に" + one() + "人", lambda: f"<{rnd.randint(100, 999)}>円", lambda: two(10, 24) + "時" + two(10, 59) + "分", lambda: rnd.choice(["本当か<!?>", "そうだ<!!>"])]
    texts = []
    for _ in range(11):
        text = ""
        while len(text) < 24:
            text += rnd.choice(PHRASES)[:rnd.randint(2, 7)] + rnd.choice(kinds)()
        texts.append(text + "。")
    page = "".join("<p>" + re.sub("<([^>]*)>", r"<b>\1</b>", text) + "</p>" for text in texts)
    return "body{writing-mode:vertical-rl;height:32em}p{margin:0 .5em}b{font-weight:normal;text-combine-upright:all}", page, [re.sub("[<>]", "", text) for text in texts]


KINDS = [grid, lines, bare, receipt, form, words, figures, columns, contents, captions, boxes, framed, numbers]
FACES = ["mincho2", "bizgothic", "gothic", "mincho"]


def main():
    output = Path(sys.argv[1])
    output.mkdir(parents=True, exist_ok=True)
    faces = fonts(Path(__file__).parent / "fonts")
    truth = []
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=os.environ.get("CHROMIUM"))
        for i, kind in enumerate(KINDS * 2):
            css, html, texts = kind()
            size, is_photo = rnd.choice([20, 24, 30]), (i + i // len(KINDS)) % 2 == 1
            tab = browser.new_page(viewport=dict(width=size * rnd.choice([34, 40]), height=400))
            source = output / "page.html"
            source.write_text(f"<!doctype html><html lang=ja><meta charset=utf-8><style>{faces}body{{margin:0;padding:{size * 2}px;background:#fff;color:#1a1a1a;font:{size}px/{rnd.choice([1.5, 1.7])} {rnd.choice(FACES)}}}"
                              f"p{{margin:.8em 0}}h3{{font-size:120%;margin:.4em 0}}table{{margin:.8em 0;border-collapse:collapse}}{css}</style><body>{html}")
            tab.goto(source.resolve().as_uri())
            tab.evaluate("document.fonts.ready")
            picture = cv2.imdecode(np.frombuffer(tab.screenshot(full_page=True), np.uint8), cv2.IMREAD_COLOR)
            tab.close()
            source.unlink()
            if is_photo:
                picture = photograph(picture, np.random.default_rng(SEED * 100 + i), tilt=rnd.uniform(-2.5, 2.5), angle=.1, light=.8, noise=3, blur=.6, shadow=.2)
            file = f"{kind.__name__}-{i // len(KINDS) + 1}.jpg"
            cv2.imwrite(str(output / file), picture, [cv2.IMWRITE_JPEG_QUALITY, 85])
            print(f"{file:20} {picture.shape[1]}x{picture.shape[0]}", flush=True)
            truth.append(dict(file=file, category=kind.__name__, direction="v" if kind is numbers else "h", kind="photo-like" if is_photo else "rendered", text="\n".join(texts)))
        browser.close()
    (output / "truth.json").write_text(json.dumps(truth, ensure_ascii=False, indent=1) + "\n")


if __name__ == "__main__":
    main()
