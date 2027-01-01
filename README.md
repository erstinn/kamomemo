# KamoMemo 🦆

An Android and iPhone app for collecting Japanese vocabulary from pictures. Take a photo, pick one
from the gallery or share one from another app; KamoMemo reads the text offline and shows the words worth
noting, with readings and English definitions. Copy a word or a whole sentence on the phone, or
send it straight to the clipboard of your Arch PC, MacBook or Windows PC.

- **Vocab**: words in dictionary form with their reading. Particles, auxiliaries, pronouns, numbers
  and punctuation are left out. Nouns that form a word in JMdict are merged (口座 + 振替 → 口座振替)
  and can be split again. Easy words can be hidden by JLPT level, known words one by one.
- **Sentence**: tap to select a whole sentence. Lines broken by wrapping are rejoined first.
- **History**: every scan with its picture and the words copied from it, on the phone only.

Good to know:

- It reads horizontal and vertical print, also both on one page: notices, novels, textbooks, manga,
  signs and screenshots. Furigana are left out of the text. If a page is taken for the wrong
  direction, set the right one in Settings under *Text in pictures*.
- When a character was taken for one that looks nearly the same, like タ方 for 夕方, and the words around
  it leave no doubt, KamoMemo corrects it and says so. *Review* shows each of these places and takes the
  correction back with a tap. It also shows characters that may be wrong.
- It is made for print. Neat handwriting can work, but sound effects in manga and ornamental lettering
  often do not.
- Android and the iPhone read with the same three small neural networks, which are part of the app.
  Nothing leaves the phone except what you copy to your computer.
- The first scan after an install takes longer, because the dictionary is unpacked once.

## Android

You need JDK 17 or newer, the Android SDK (platform 37.2) and a phone with Android 8 or newer.
Turn on USB debugging on the phone, then:

```bash
./gradlew installRelease
```

Android runs a debug build at half the speed, so take `installDebug` only to look for a mistake. Either can be
installed over the other, and your scans stay.

If the SDK is not found, set `ANDROID_HOME` or put `sdk.dir=/path/to/sdk` in `local.properties`.

## iPhone

You need an iPhone with iOS 16 or newer and an Apple ID; a free one will do. Apple does not let you
simply open an app file, so a tool on the computer has to sign it with your Apple ID first.

1. Open the newest successful [iPhone run](https://github.com/erstinn/kamomemo/actions/workflows/ios.yml)
   while signed in to GitHub, download **KamoMemo-iPhone** at the bottom of the page and unzip it.
   Inside is `KamoMemo.ipa`.
2. Get [iloader](https://github.com/nab138/iloader), which runs on Linux, macOS and Windows. On Linux it
   also needs `usbmuxd`. For Arch there is a community package, `iloader-bin` in the AUR.
3. Connect the iPhone with a cable, sign in to iloader with your Apple ID, choose *Import IPA* and pick
   `KamoMemo.ipa`.
4. On the iPhone, allow your Apple ID under Settings, General, VPN & Device Management, and turn on
   Developer Mode under Settings, Privacy & Security.

With a free Apple ID the app stops opening after 7 days. Install it again the same way to go on; your
scans and settings stay, as long as you do not delete the app. SideStore, which iloader can install
too, renews the apps you install with it on the phone itself.

On a Mac with Xcode you can also build it yourself:

```bash
brew install xcodegen
./gradlew :core:iosData
cd iosApp && xcodegen && open KamoMemo.xcodeproj
```

Then choose your Apple ID as the team under *Signing & Capabilities* and press Run. At first, Xcode makes a debug
build, which takes up to three times as long to read a picture. For everyday use, set *Build Configuration* to
*Release* under *Product*, *Scheme*, *Edit Scheme*, *Run*.

The second command also downloads ONNX Runtime, which runs the networks. For the iPhone, Microsoft publishes it as
part of its [NuGet package](https://www.nuget.org/packages/Microsoft.ML.OnnxRuntime).

What differs from Android:

- To open a picture from another app, tap Share and then *KamoMemo*.
- The first copy to a computer makes iOS ask whether KamoMemo may find devices on your local network. Allow it.
- The computer must have an Ed25519 or ECDSA host key, which OpenSSH makes by default. RSA alone is not enough.

## Copy to your computers

The phone sends the text over SSH to a small script on the computer, which puts it on the clipboard:
with `wl-copy` (Wayland) or `xclip` (X11) on Linux, `pbcopy` on a Mac, and a scheduled task on
Windows. Add as many computers as you like; the button sends to the one used last, and the arrow
beside it lists the others.

1. In the app, open Settings and choose a computer or add one. Enter its address and your user name,
   and create a key.
2. Turn on the computer's SSH server if it is not running yet:

   | System  | How |
   | ------- | --- |
   | Arch    | `sudo systemctl enable --now sshd` |
   | Mac     | System Settings, General, Sharing, Remote Login |
   | Windows | In a Terminal run as administrator: `Add-WindowsCapability -Online -Name OpenSSH.Server~~~~0.0.1.0`, then `Set-Service sshd -StartupType Automatic` and `Start-Service sshd` |

3. In the KamoMemo folder on the computer, run the command the app shows. It installs the script, tells
   you what is missing, and asks before it allows the key. On Linux and a Mac:

   ```bash
   pc/install.sh "ssh-ed25519 AAAA... kamomemo-android"
   ```

   On Windows, in a Terminal run as administrator:

   ```powershell
   powershell -ExecutionPolicy Bypass -File pc\windows\install.ps1 "ssh-ed25519 AAAA... kamomemo-android"
   ```

4. In the app, tap *Send a test text* and compare the fingerprint with the one the script printed.

How it is kept safe:

- Key login only. The key is made on the phone, used for nothing else, and stored encrypted with a
  key from the Android Keystore, or in the iPhone's Keychain.
- In `authorized_keys` the key is limited to the clipboard script with `restrict,command="..."`: no
  shell, no forwarding.
- Each computer's host key is pinned after you confirm it. A different key is refused before anything is sent.
- The text travels on stdin and is never part of a command.

## How it reads a picture

1. One network finds the lines of text, in rows, in columns or askew. It looks at small print a second time,
   enlarged and in overlapping tiles.
2. Each line is cut out of the picture, laid flat and read by a second network, which has learned Japanese
   print in both directions. From a photo of more than 16 megapixels, small print is cut out at full size.
   A line that is hard to read is read once more without the shadows on it, and a short one also from closer
   by. The surest reading counts.
3. If a character is still in doubt, a third network reads the line as well. It has learned signs, packages and
   screens rather than books, so the two rarely make the same mistake. What both think possible counts most, and
   where they see nothing alike, there is usually nothing to read.
4. If the longest lines make more sense turned around, the photo was taken the wrong way up and is read again.
5. The places of the lines tell what is a column, a text box, a speech bubble or furigana, and what comes first.
   Lines are put together where they meet in the middle of a sentence. The labels on a sign or a package stay apart.
6. Look-alikes are tried in the place of doubtful characters. One is put in if the dictionary then finds a
   word that was not there before and the sentence becomes much likelier. Words are never added or reworded.

[benchmark](benchmark/README.md) has the test pictures and what was measured with them.

## How it is put together

| Folder  | What is in it |
| ------- | ------------- |
| `core`  | Reading pictures, correcting look-alikes, sentences, vocabulary, dictionary queries, SSH on Android |
| `shared` | What both phones share: Compose screens, history, settings |
| `app`   | The Android app: the dictionary, the networks and the launcher icon |
| `iosApp` | The iPhone app: a small Swift shell with SSH and ONNX Runtime |
| `pc`    | The clipboard scripts for Linux, Mac and Windows, and their installers |
| `tools` | `build_dictionary.py` and `build_ocr_models.py`, which make the files in `app/src/main/assets` |
| `benchmark` | Pictures with Japanese text, and how well they were read |

## Tests

```bash
./gradlew test                  # reading pictures, vocabulary, SSH against a real sshd, and the app's screens
pc/test.sh                      # the clipboard script on a private X11 and Wayland session
./gradlew connectedAndroidTest  # reading a picture and the Android Keystore, on a phone or emulator
```

The iPhone tests need a Mac. GitHub runs them on every push, see `.github/workflows/ios.yml`.
It also tries the clipboard scripts on a Mac and on Windows, see `.github/workflows/pc.yml`.

The SSH tests start their own `sshd` on a free port with its own configuration. They do not touch
`/etc/ssh` or `~/.ssh`. `./gradlew test` also writes pictures of the screens to `app/build/screenshots`.

## Updating the dictionary

EDRDG asks for JMdict to be kept up to date. Set the release and its checksum at the top of
`tools/build_dictionary.py`, then run:

```bash
python3 tools/build_dictionary.py
```

`tools/build_ocr_models.py` makes the networks in the same way. Its first lines say what it needs. Measure
again after a change, as [benchmark](benchmark/README.md) explains.

## Credits

- [JMdict](https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project), property of the Electronic
  Dictionary Research and Development Group, used in conformance with the Group's
  [licence](https://www.edrdg.org/edrdg/licence.html) (CC BY-SA 4.0), converted from
  [jmdict-simplified](https://github.com/scriptin/jmdict-simplified)
- JLPT levels from [Jonathan Waller's JLPT Resources](https://www.tanos.co.uk/jlpt/) (CC BY), matched to
  JMdict by Stephen Kraus in [yomitan-jlpt-vocab](https://github.com/stephenmk/yomitan-jlpt-vocab) (CC BY-SA 4.0)
- `jmdict.bin` combines the two and is available under CC BY-SA 4.0
- The network that reads lines comes from [NDLOCR-Lite](https://github.com/ndl-lab/ndlocr-lite) by the National
  Diet Library of Japan (CC BY 4.0). It was changed: it stops at the end of a line, checks once instead of ten
  times, stores its weights in 8 bits and tells its second choices
- The networks that find lines and give the second opinion are [PP-OCRv6](https://github.com/PaddlePaddle/PaddleOCR)
  tiny and small by PaddlePaddle (Apache License 2.0), taken from
  [OnnxOCR](https://github.com/jingsongliujing/OnnxOCR). The latter was changed: it knows only the characters of
  Japanese print, stores its weights in 8 bits and tells its second choices
- [ONNX Runtime](https://github.com/microsoft/onnxruntime) by Microsoft (MIT) runs all three
- [Kuromoji](https://github.com/atilika/kuromoji) with IPADIC, [JSch](https://github.com/mwiede/jsch),
  [Bouncy Castle](https://www.bouncycastle.org/), [SwiftNIO SSH](https://github.com/apple/swift-nio-ssh)
  and the Rounded M+ font

The full licence texts are in the app under Settings, About.
