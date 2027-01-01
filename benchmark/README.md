# How well KamoMemo reads pictures

Up to version 1.1, KamoMemo read pictures with ML Kit on Android and with Apple's Vision on the iPhone. Version
1.2 brings its own networks. Here both versions have read the same pictures on the same machine.

**None of this was measured on a real phone.** The Android numbers come from an emulator and the iPhone numbers from
a simulator, both on GitHub's computers. A phone should read the same text, apart from a rounding error here and
there, but not at the same speed. The times only tell which version is faster.

| Set |  | Android 1.1 | Android 1.2 | iPhone 1.1 | iPhone 1.2 |
|---|---|---:|---:|---:|---:|
| `test` | Wrong characters, % | 40.2 | 0.2 | 46.3 | 0.2 |
| `test` | Misread, order aside, % | 20.9 | 0.2 | 45.7 | 0.2 |
| `test` | Sentences without a mistake, % | 44.8 | 95.2 | 46.2 | 94.3 |
| `real` | Wrong characters, % | 69.1 | 8.3 | 65.0 | 8.6 |
| `real` | Misread, order aside, % | 50.5 | 1.7 | 59.2 | 1.8 |
| `real` | Sentences without a mistake, % | 13.3 | 69.3 | 18.7 | 62.7 |
| `photos` | Wrong characters, % | 63.5 | 41.8 | 56.7 | 43.1 |
| `photos` | Misread, order aside, % | 38.5 | 18.7 | 32.4 | 19.6 |
| `photos` | Sentences without a mistake, % | 13.7 | 33.1 | 23.9 | 33.9 |
| `unseen` | Wrong characters, % | 38.9 | 0.1 | 45.8 | 0.1 |
| `unseen` | Sentences without a mistake, % | 51.9 | 97.2 | 46.7 | 96.3 |
| `layouts` | Wrong characters, % | 26.0 | 0.2 | 31.8 | 0.4 |
| `layouts` | Sentences without a mistake, % | 67.0 | 97.0 | 85.7 | 95.9 |

For 1.1, ML Kit and Vision are called as that version did, and its own code puts their lines together. On the iPhone
that last step was done afterwards, on a computer.

On Android, 71 of the 85 `photos` are read better than before and 5 worse; on the iPhone, 58 of the 85 `photos` are
read better than before and 20 worse.

## The pictures

| Set | Pictures | Characters | What is in it |
|---|---:|---:|---|
| `test` | 37 | 5,278 | Made for this purpose: notices, novels, textbooks, manga, posters and screenshots, horizontal, vertical and both on one page, with and without furigana. 24 are clean, 13 look like photos: in the dark, in shadow, tilted, seen from the side, with 12 and 48 megapixels |
| `real` | 17 | 1,899 | A page of a magazine, a book scan, a street sign, two handwritten pages and twelve pieces of manga |
| `photos` | 85 | 20,188 | What people photograph every day: 26 signs, 17 packages, 10 pages, 9 screens, 9 posters and covers, 6 tickets and receipts, 2 menus, 2 forms, 2 handwritten notes, 1 manga page and 1 map |

- The pictures in `real` and `photos` belong to others. So only their addresses, their authors and what is written
  on them are in this repository; `tools/benchmark/fetch_real.py` downloads the pictures.
- 78 of the 85 `photos` come from Flickr by way of Open Images, where they were made smaller, to 1024 pixels on the
  long side. A phone takes photos with four times as many in each direction, so its small print is easier to read.
- Most of what is *too many* in `real` is really there: 131 characters on the magazine page that are missing in its
  transcription.
- Three more sets are made by `tools/benchmark` when they are needed: `dev` (37 pictures, to develop with), `unseen`
  (37 of the same kinds as `test`, with other texts and fonts) and `layouts` (26 pages with tables, boxes, captions
  and several columns). The app was later improved with these two as well; what it read the first time is further down.

## What the numbers mean

- **Wrong characters**: how many characters one would have to change, add or take out to get the right text, for
  every 100 that are really there. Also known as CER. Text in the wrong place counts as wrong. On a map or a shelf
  full of packages there is no right order, so there this number says little.
- **Misread, order aside**: how many characters are missing or wrong if every paragraph may be anywhere.
- **Text found** and **in the right order**: the text is cut into pieces of eight characters. How many of them
  are in the result, with at most a third of each misread, and how many follow the piece before them.
- **Sentences without a mistake**: this is what counts for copying a sentence. One character too many, or a line
  of another text in the middle of it, and it is out.

## Android

|  | `test`, 1.1 | `test`, 1.2 | `real`, 1.1 | `real`, 1.2 | `photos`, 1.1 | `photos`, 1.2 |
|---|---:|---:|---:|---:|---:|---:|
| Wrong characters, % | 40.2 | 0.2 | 69.1 | 8.3 | 63.5 | 41.8 |
| · missing | 6.8 | 0.1 | 11.6 | 0.9 | 34.2 | 19.7 |
| · misread | 28.0 | 0.1 | 52.6 | 0.9 | 23.7 | 17.2 |
| · too many | 5.4 | 0.0 | 4.8 | 6.5 | 5.6 | 4.8 |
| Misread, order aside, % | 20.9 | 0.2 | 50.5 | 1.7 | 38.5 | 18.7 |
| Text found, % | 90.7 | 100.0 | 72.7 | 97.5 | 59.9 | 78.3 |
| In the right order, % | 75.6 | 98.5 | 55.1 | 95.6 | 44.6 | 64.8 |
| Sentences without a mistake, % | 44.8 | 95.2 | 13.3 | 69.3 | 13.7 | 33.1 |
| Sentences at most 10 % off, % | 60.0 | 99.0 | 13.3 | 76.0 | 19.6 | 38.2 |
| Time per picture, ms: mean | 1,727 | 839 | 1,545 | 1,068 | 2,806 | 4,305 |
| Time per picture, ms: half are faster than | 1,624 | 783 | 474 | 334 | 1,532 | 1,449 |
| Most memory, MB | 328 | 408 | 318 | 409 | 383 | 408 |

## iPhone

*Document reader* is Apple's newest one, which needs iOS 26. KamoMemo has never used it; it is here to compare with.

|  | `test`, 1.1 | `test`, 1.2 | `test`, Document reader | `real`, 1.1 | `real`, 1.2 | `real`, Document reader | `photos`, 1.1 | `photos`, 1.2 | `photos`, Document reader |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| Wrong characters, % | 46.3 | 0.2 | 2.4 | 65.0 | 8.6 | 13.7 | 56.7 | 43.1 | 47.0 |
| · missing | 45.9 | 0.1 | 0.5 | 61.5 | 1.2 | 2.1 | 30.1 | 20.4 | 26.4 |
| · misread | 0.1 | 0.1 | 0.6 | 3.2 | 0.9 | 4.6 | 21.7 | 17.5 | 14.1 |
| · too many | 0.4 | 0.1 | 1.2 | 0.3 | 6.5 | 7.1 | 5.0 | 5.1 | 6.6 |
| Misread, order aside, % | 45.7 | 0.2 | 0.9 | 59.2 | 1.8 | 6.7 | 32.4 | 19.6 | 25.4 |
| Text found, % | 54.6 | 99.8 | 99.4 | 38.0 | 96.7 | 91.7 | 63.1 | 77.9 | 71.0 |
| In the right order, % | 53.8 | 98.4 | 97.7 | 34.2 | 94.7 | 89.8 | 49.3 | 64.3 | 57.8 |
| Sentences without a mistake, % | 46.2 | 94.3 | 81.0 | 18.7 | 62.7 | 33.3 | 23.9 | 33.9 | 26.4 |
| Sentences at most 10 % off, % | 48.1 | 98.6 | 89.0 | 26.7 | 73.3 | 53.3 | 27.8 | 38.7 | 31.8 |
| Time per picture, ms: mean | 2,851 | 1,053 | 2,930 | 1,035 | 1,243 | 1,429 | 3,110 | 5,673 | 3,488 |
| Time per picture, ms: half are faster than | 2,864 | 916 | 2,999 | 505 | 408 | 690 | 2,746 | 1,751 | 3,015 |
| Most memory, MB | 395 | 612 | – | 334 | 485 | – | 375 | 571 | – |

## Time

What is read is the same in every run, to the letter. The time is not, because GitHub's computers are not all equally
fast. Here are all runs with this reader, four on the emulator and three on the simulator, each with a release build.
Both versions read one after the other on the same computer, so the last column says more than the others.

| Time per picture, ms | 1.1 | 1.2 | 1.2 takes … times as long |
|---|---:|---:|---:|
| Android, `test`: mean | 1,046 to 1,985 | 642 to 957 | 0.5 to 0.6 |
| Android, `real`: mean | 948 to 1,786 | 866 to 1,302 | 0.7 to 0.9 |
| Android, `photos`: half are faster than | 948 to 1,755 | 1,193 to 1,754 | 0.9 to 1.3 |
| Android, `photos`: mean | 1,703 to 3,229 | 3,424 to 5,152 | 1.5 to 2.0 |
| iPhone, `test`: mean | 2,593 to 2,851 | 762 to 1,053 | 0.3 to 0.4 |
| iPhone, `real`: mean | 879 to 1,035 | 913 to 1,243 | 0.9 to 1.2 |
| iPhone, `photos`: half are faster than | 2,590 to 2,794 | 1,330 to 1,751 | 0.5 to 0.6 |
| iPhone, `photos`: mean | 2,851 to 3,110 | 4,270 to 5,673 | 1.5 to 1.8 |

Where there are many labels that are hard to read, it takes much longer: in the run of the table, one of ten `photos`
needs more than 11 seconds on the emulator (1.1: 6), and the slowest, a town map, 28.

## By kind of picture

Wrong characters in %.

| Set | Kind | Pictures | Android 1.1 | Android 1.2 | iPhone 1.1 | iPhone 1.2 |
|---|---|---:|---:|---:|---:|---:|
| `test` | furigana | 3 | 30.5 | 0.0 | 24.0 | 0.0 |
| `test` | high-resolution | 3 | 28.3 | 0.1 | 33.5 | 0.0 |
| `test` | horizontal | 3 | 0.8 | 0.0 | 0.2 | 0.0 |
| `test` | look-alike | 2 | 45.7 | 0.5 | 50.0 | 0.0 |
| `test` | low-light | 3 | 31.0 | 0.2 | 33.1 | 1.0 |
| `test` | manga | 2 | 81.7 | 2.9 | 99.0 | 2.9 |
| `test` | mixed | 2 | 62.0 | 0.5 | 57.8 | 1.0 |
| `test` | novel | 3 | 83.0 | 0.1 | 100.0 | 0.1 |
| `test` | perspective | 4 | 39.8 | 0.0 | 44.9 | 0.0 |
| `test` | screenshot | 3 | 1.9 | 0.4 | 0.4 | 0.4 |
| `test` | textbook | 3 | 17.5 | 0.0 | 21.5 | 0.0 |
| `test` | vertical-multi | 3 | 86.1 | 0.0 | 100.0 | 0.0 |
| `test` | vertical-single | 3 | 9.6 | 0.0 | 100.0 | 0.0 |
| `test` | **all horizontal ones** | 17 | 2.5 | 0.1 | 1.0 | 0.1 |
| `test` | **all vertical ones** | 18 | 83.7 | 0.2 | 100.0 | 0.3 |
| `test` | **all with both** | 2 | 62.0 | 0.5 | 57.8 | 1.0 |
| `real` | book scan | 1 | 19.6 | 3.8 | 9.3 | 4.6 |
| `real` | handwriting | 2 | 66.2 | 2.8 | 54.9 | 2.1 |
| `real` | magazine | 1 | 93.1 | 11.6 | 95.1 | 11.7 |
| `real` | manga crop | 12 | 81.4 | 7.6 | 62.1 | 9.0 |
| `real` | sign | 1 | 10.8 | 0.0 | 2.7 | 0.0 |
| `real` | **all horizontal ones** | 6 | 22.4 | 3.3 | 9.5 | 3.8 |
| `real` | **all vertical ones** | 10 | 99.4 | 7.1 | 91.1 | 8.3 |
| `real` | **all with both** | 1 | 93.1 | 11.6 | 95.1 | 11.7 |

Misread in %, order aside. This is the fairer number for photos with many separate texts.

| Set | Kind | Pictures | Android 1.1 | Android 1.2 | iPhone 1.1 | iPhone 1.2 |
|---|---|---:|---:|---:|---:|---:|
| `photos` | form | 2 | 26.4 | 10.9 | 21.8 | 10.9 |
| `photos` | handwriting | 2 | 90.5 | 59.5 | 52.4 | 59.5 |
| `photos` | manga | 1 | 66.9 | 1.2 | 98.2 | 1.2 |
| `photos` | map | 1 | 21.6 | 3.5 | 13.6 | 4.6 |
| `photos` | menu | 2 | 34.5 | 14.8 | 30.6 | 15.4 |
| `photos` | package | 17 | 51.4 | 33.3 | 39.5 | 33.4 |
| `photos` | page | 10 | 30.1 | 6.5 | 25.9 | 7.6 |
| `photos` | poster or cover | 9 | 46.1 | 33.0 | 37.5 | 33.0 |
| `photos` | screen | 9 | 18.0 | 15.2 | 16.1 | 16.2 |
| `photos` | sign | 26 | 74.7 | 47.9 | 60.7 | 50.2 |
| `photos` | ticket or receipt | 6 | 22.3 | 9.2 | 23.0 | 9.8 |
| `photos` | **all horizontal ones** | 69 | 33.2 | 19.2 | 26.8 | 20.1 |
| `photos` | **all vertical ones** | 8 | 62.5 | 19.9 | 73.0 | 22.4 |
| `photos` | **all with both** | 8 | 50.5 | 16.2 | 39.4 | 16.4 |

## Read for the first time

A program can be fitted to the pictures it is developed with. So each new batch of photos was read once by the code
as it was, and the result was put aside before anybody looked at what went wrong. Only then was the code developed
further with them. The first number is the honest one for a photo that KamoMemo has never seen. The batches differ
in how hard they are, and the fourth came last: after it, only the joining of lines has changed.

| Photos | Pictures | Wrong characters: first reading | now | Misread, order aside: first reading | now | Sentences without a mistake: first reading | now |
|---|---:|---:|---:|---:|---:|---:|---:|
| First batch | 7 | 41.4 | 14.7 | 8.1 | 3.4 | 47.1 | 59.2 |
| Second batch | 35 | 45.5 | 45.3 | 25.1 | 21.1 | 20.8 | 29.4 |
| Third batch | 27 | 57.3 | 46.5 | 33.8 | 22.9 | 20.7 | 29.8 |
| Fourth batch | 16 | 84.0 | 84.0 | 40.5 | 40.5 | 25.4 | 28.2 |
| **All** | 85 | 51.9 | 41.6 | 23.7 | 18.7 | 25.7 | 33.7 |

The first readings of the other sets had 0.5 % wrong characters (`unseen`, 92.5 % of the sentences without a mistake)
and 4.0 % (`layouts`, 95.0 %). `test` and `real` have been there from the beginning, so there is no such number for
them.

These and the following numbers were measured with the same code on a Linux computer with four cores.

## Compared with other free readers

As they come, on the same pictures. Google Lens is not in the table: it only works online, and sending pictures away
is what this app wants to avoid.

| Set |  | Tesseract 5 | PP-OCRv6 small | NDLOCR-Lite | KamoMemo 1.2 |
|---|---|---:|---:|---:|---:|
| `test` | Wrong characters, % | 39.7 | 38.9 | 7.7 | 0.2 |
| `test` | Misread, order aside, % | 19.8 | 21.8 | 6.7 | 0.2 |
| `test` | Text found, % | 80.2 | 91.2 | 91.9 | 100.0 |
| `test` | Sentences without a mistake, line breaks aside, % | 44.8 | 51.4 | 84.3 | 95.2 |
| `test` | Time per picture, ms | 1,535 | 591 | 1,086 | 280 |
| `real` | Wrong characters, % | 47.7 | 75.6 | 9.6 | 8.4 |
| `real` | Misread, order aside, % | 42.5 | 51.6 | 7.6 | 1.7 |
| `real` | Text found, % | 51.2 | 83.1 | 89.3 | 97.1 |
| `real` | Sentences without a mistake, line breaks aside, % | 10.7 | 33.3 | 60.0 | 73.3 |
| `real` | Time per picture, ms | 769 | 573 | 1,219 | 375 |
| `photos` | Wrong characters, % | 74.3 | 59.6 | 64.5 | 41.6 |
| `photos` | Misread, order aside, % | 64.1 | 32.5 | 38.2 | 18.7 |
| `photos` | Text found, % | 27.2 | 69.8 | 54.7 | 78.2 |
| `photos` | Sentences without a mistake, line breaks aside, % | 5.2 | 34.1 | 20.8 | 46.6 |
| `photos` | Time per picture, ms | 1,355 | 504 | 1,092 | 1,082 |

The others give back the text line by line, while KamoMemo also puts the lines of a sentence together. So that this
does not count here, line breaks are left out of the sentences. Tesseract was told whether the text is vertical. The
time of NDLOCR-Lite is that of a whole run, with loading its networks, divided by the number of pictures.

| Reader | Licence | Size of the networks | In KamoMemo |
|---|---|---:|---|
| ML Kit, Japanese | Google's terms, closed | 2.5 MB, its library 11 MB | Until 1.1, on Android. Reads a single column, but garbles several side by side |
| Apple Vision | part of iOS | – | Until 1.1, on the iPhone. Reads no vertical text; only the document reader of iOS 26 does |
| Tesseract 5, best data | Apache 2.0 | 14 MB for each direction | No: it misreads more of the `photos` than any other, and has to be told the direction |
| PP-OCRv6 small | Apache 2.0 | 10 MB to find lines, 21 MB to read them | Its reader, cut down to 4 MB, as the second opinion. Lines are found by *tiny*, 1.8 MB. Good at signs, packages and screens, weak in vertical text, where it gets nearly half of the characters wrong |
| NDLOCR-Lite | CC BY 4.0 | 37 MB to read short lines, 80 MB for long ones, 69 MB for the layout | Its reader for short lines, 9.4 MB in 8 bits, as the first opinion. Good at books and magazines in both directions, weak at signs and packages |
| manga-ocr | Apache 2.0 | about 400 MB | No: too large, and it only reads one speech bubble at a time. Not measured, because it could not be downloaded here |

KamoMemo adds what lies between the networks: cutting lines out, shadows, weighing two readings, tables, columns,
furigana, look-alikes. ONNX Runtime (MIT licence) runs them on both phones.

The app has grown. For Android phones with a 64-bit processor it is 86 MB, 26 of them for ONNX Runtime and 15 for the
networks; version 1.1 was 72 MB, 12 of them only for emulators. Packed, the iPhone app went from 47 to 68 MB.

## What was tried

**Cleaning pictures up.** 536 printed lines, spoiled on purpose: dark, pale, in shadow, noisy, out of focus, shaken,
tiny or white on dark. Each was read after each kind of treatment; wrong characters in %.

| As it is | Even light | Local contrast | Stretched contrast | Less noise | Sharper | Black and white | Inverted |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 4.4 | 1.0 | 1.9 | 4.4 | 4.2 to 5.0 | 5.0 | 11.6 | 4.7 |

Removing shadows helps most. Local contrast does the same job less well, and the rest changes little or does harm.
So only shadows are removed, and only where a line is unevenly lit or hard to read. A line in doubt is read both
ways, and the surer reading counts. That leaves 0.8. At the edge of a shadow, wrong characters go down from 29.4
to 0.5.

**A second reader.** By itself, the small reader of PP-OCRv6 is worse than that of NDLOCR-Lite: on all trial pictures
together, it had 1,013 fewer characters right. Asked only about lines in which the first is less than 90 % sure of
a character, and then weighed against it, it brings 600 more. A clean page asks it for 8 % of the lines, a busy
photo for 69 %. Cut down from 18,709 characters to the 6,683 of Japanese print, and to 8 bits, it is 4 MB instead of
21 and no worse.

**Looking twice.** The finder sees the picture with 1,280 pixels on its long side, and if there is small print, once
more enlarged and in overlapping tiles. In `photos` that finds 78.2 instead of 74.5 % of the text, for twice the
time. Clean pages do not need it and do not get it.

**Less effort for short lines.** A short line that is hard to read is looked at up to three times, each time with and
without shadows. Once with and without, and then only with the better of the two, would take about 15 % less time
on busy photos, but lose one in a hundred single characters. So it stays.

**A fast and an accurate mode.** Not worth a setting: the reader takes its time only where a line is hard.

**Other parts of the same families.** The *tiny* reader of PP-OCRv6 knows no kana. Its larger finder took 20 % more
time and was not better on the whole. NDLOCR-Lite's page analysis builds on DINOv3, whose licence does not suit an app
like this one.

**Apple's language correction.** Version 1.1 had turned it off, for fear that it would change rare words. Turned on,
it makes Vision read 40 of 202 pictures a little better, 21 a little worse and the others the same: 32.2 instead of
32.4 % misread in `photos`, no difference in `test`. It does not help with vertical text.

**Memory.** ONNX Runtime can keep memory for the next picture. Without that, both phones need less and are not
slower, so it is off: when this was tried, at most 381 instead of 580 MB on Android and 522 instead of 933 on the
iPhone.

Android limits how much Java memory an app may use. The reader needs 40 to 48 MB of it, and no more than 96 together
with the dictionary, even for a picture with 48 megapixels: one with more than 16 is never unpacked as a whole. This
was tried with Java on a computer.

## Lines and paragraphs

Whether two lines are one sentence is decided by their place, their length, and how one ends and the next begins.
This was checked with texts that the rules were not made with: 600 paragraphs of Wikipedia, wrapped into columns,
and short texts that have nothing to do with each other, one below the other.

| | 1.1 | 1.2 |
|---|---:|---:|
| Running text, 6 characters to the line: lines torn off, % | 49.1 | 3.5 |
| 8 to 12 characters | 2.3 to 2.4 | 3.1 to 3.2 |
| 16 to 40 characters | 2.5 to 3.2 | 2.7 to 3.2 |
| Unrelated labels, one below the other: run together, % | 15.4 to 26.9 | 6.4 to 9.2 |
| The same from right to left, in vertical text | 15.4 to 26.9 | 7.9 to 12.7 |
| Unrelated notices without a full stop (…ください, …ました): run together, % | 28.0 to 72.6 | 0.0 |

The lines that are still torn off running text are nearly all those where a sentence happens to end at the margin.

## Look-alikes

4,100 sentences from Wikipedia, photo captions and novels, printed in many fonts and made to look like bad photos:

- Of every 1,000 characters, the first reader has 7.3 wrong and both readers together 4.6.
- In what is left, KamoMemo corrected 56 places by itself: 51 rightly, 2 wrongly, and in 3 neither the old nor the
  new character was right. 52 more it only points out, because the two characters do not look the same or the
  words do not settle it; 28 of these suggestions are right.
- If a look-alike is put into a correct sentence on purpose (タ for 夕, 口 for ロ), it repairs 97 to 98 % of them.
- In 148,226 characters of correct text it changed nothing. Names, slang and rare words stay as they are, because
  a correction needs all of this: the reader was unsure, the dictionary finds a word that was not there
  before, and the sentence becomes much likelier.

## What it still cannot do

- Small print in a photo with few pixels, out of focus or in the dark. In `photos`, a fifth of the text is not found.
- Ornamental lettering, logos, brush script, sound effects in manga, dot displays, text around a bowl or a can.
- It sometimes sees letters in a pattern or an icon.
- One or two characters alone on a sign that was photographed upside down. Whole photos that lie on their side or on
  their head are no problem.
- Pages that mix vertical and horizontal text in several tiers can come out in the wrong order.
- Photos with hundreds of labels take many times as long as a page. The app shows how far it has come, and can be
  stopped.

## Do it yourself

On a computer, with the same code as on the phones:

```bash
./gradlew :core:ocrBenchmark --args="../benchmark/test build/out.json"
```

```bash
pip install rapidfuzz numpy
```

```bash
python3 tools/benchmark/score.py benchmark/test benchmark/results/android-before-test.json core/build/out.json --each
```

On GitHub, *OCR benchmark* does this on an emulator and a simulator whenever the code that reads pictures changes.
On an Android phone or emulator that is connected, `tools/benchmark/android.sh` does the same.

The other sets:

```bash
python3 tools/benchmark/fetch_real.py
```

```bash
python3 tools/benchmark/make_pages.py unseen benchmark/unseen
```

```bash
python3 tools/benchmark/make_layouts.py benchmark/layouts
```

`results` holds what each version and each of the other readers has read in `test`, `real` and `photos`, how long it
took, how much memory was used, and the first readings.
