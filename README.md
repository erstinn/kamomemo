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

- It is made for horizontal text. In a test with vertical text, ML Kit missed some characters and
  gave the columns in the wrong order.
- Android reads pictures with ML Kit, the iPhone with Apple's own text recognition. Both work offline,
  but may read a difficult picture differently.
- The first scan after an install takes longer, because the dictionary is unpacked once.
- The app keeps pictures and text on the phone. On Android, ML Kit may send Google usage statistics; Google
  [states](https://developers.google.com/ml-kit/android-data-disclosure) that these do not include
  your pictures or text.

## Android

You need JDK 17 or newer, the Android SDK (platform 37.2) and a phone with Android 8 or newer.
Turn on USB debugging on the phone, then:

```bash
./gradlew installDebug
```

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

Then choose your Apple ID as the team under *Signing & Capabilities* and press Run.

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

## How it is put together

| Folder  | What is in it |
| ------- | ------------- |
| `core`  | Line joining, sentences, vocabulary, dictionary queries, SSH on Android |
| `shared` | What both phones share: Compose screens, history, settings |
| `app`   | The Android app: ML Kit and the launcher icon |
| `iosApp` | The iPhone app: a small Swift shell with SSH |
| `pc`    | The clipboard scripts for Linux, Mac and Windows, and their installers |
| `tools` | `build_dictionary.py`, which makes `app/src/main/assets/jmdict.bin` |

## Tests

```bash
./gradlew test                  # text, vocabulary, SSH against a real sshd, and the app's screens
pc/test.sh                      # the clipboard script on a private X11 and Wayland session
./gradlew connectedAndroidTest  # ML Kit and the Android Keystore, on a phone or emulator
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

## Credits

- [JMdict](https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project), property of the Electronic
  Dictionary Research and Development Group, used in conformance with the Group's
  [licence](https://www.edrdg.org/edrdg/licence.html) (CC BY-SA 4.0), converted from
  [jmdict-simplified](https://github.com/scriptin/jmdict-simplified)
- JLPT levels from [Jonathan Waller's JLPT Resources](https://www.tanos.co.uk/jlpt/) (CC BY), matched to
  JMdict by Stephen Kraus in [yomitan-jlpt-vocab](https://github.com/stephenmk/yomitan-jlpt-vocab) (CC BY-SA 4.0)
- `jmdict.bin` combines the two and is available under CC BY-SA 4.0
- [Kuromoji](https://github.com/atilika/kuromoji) with IPADIC, [JSch](https://github.com/mwiede/jsch),
  [Bouncy Castle](https://www.bouncycastle.org/), ML Kit, [SwiftNIO SSH](https://github.com/apple/swift-nio-ssh) and the Rounded M+ font

The full licence texts are in the app under Settings, About.
