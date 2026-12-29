# KamoMemo 🦆

An Android app for collecting Japanese vocabulary from pictures. Take a photo, pick one from the
gallery or share one from another app; KamoMemo reads the text offline and shows the words worth
noting, with readings and English definitions. Copy a word or a whole sentence on the phone, or
send it straight to the clipboard of your PC.

- **Vocab**: words in dictionary form with their reading. Particles, auxiliaries, pronouns, numbers
  and punctuation are left out. Nouns that form a word in JMdict are merged (口座 + 振替 → 口座振替)
  and can be split again. Easy words can be hidden by JLPT level, known words one by one.
- **Sentence**: tap to select a whole sentence. Lines broken by wrapping are rejoined first.
- **History**: every scan with its picture and the words copied from it, on the phone only.

Good to know:

- It is made for horizontal text. In a test with vertical text, ML Kit missed some characters and
  gave the columns in the wrong order.
- The first scan after an install takes longer, because the dictionary is unpacked once.
- The app keeps pictures and text on the phone. ML Kit may send Google usage statistics; Google
  [states](https://developers.google.com/ml-kit/android-data-disclosure) that these do not include
  your pictures or text.

## Build and install

You need JDK 17 or newer, the Android SDK (platform 37.2) and a phone with Android 8 or newer.
Turn on USB debugging on the phone, then:

```bash
./gradlew installDebug
```

If the SDK is not found, set `ANDROID_HOME` or put `sdk.dir=/path/to/sdk` in `local.properties`.

## Copy to Arch

The phone sends the text over SSH to a small script, which hands it to `wl-copy` (Wayland) or
`xclip` (X11).

1. In the app, open Settings, enter the PC's address and your user name, and create a key.
2. On the PC, run the command the app shows. It installs `kamomemo-clip` to `~/.local/bin`, tells
   you what is missing, and asks before it adds the key to `~/.ssh/authorized_keys`:

   ```bash
   pc/install.sh "ssh-ed25519 AAAA... kamomemo-android"
   ```

3. In the app, tap *Send a test text* and compare the fingerprint with the one the script printed.

How it is kept safe:

- Key login only. The key is made on the phone, used for nothing else, and stored encrypted with a
  key from the Android Keystore.
- In `authorized_keys` the key is limited to the clipboard script with `restrict,command="..."`: no
  shell, no forwarding.
- The PC's host key is pinned after you confirm it. A different key is refused before anything is sent.
- The text travels on stdin and is never part of a command.

## How it is put together

| Folder  | What is in it |
| ------- | ------------- |
| `core`  | Plain Kotlin, no Android: line joining, sentences, vocabulary, dictionary queries, SSH |
| `app`   | The Android app: ML Kit, Room, settings, Jetpack Compose screens |
| `pc`    | The clipboard script for the PC and its installer |
| `tools` | `build_dictionary.py`, which makes `app/src/main/assets/jmdict.bin` |

## Tests

```bash
./gradlew test                  # text, vocabulary, SSH against a real sshd, and the app's screens
pc/test.sh                      # the clipboard script on a private X11 and Wayland session
./gradlew connectedAndroidTest  # ML Kit and the Android Keystore, on a phone or emulator
```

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
  [Bouncy Castle](https://www.bouncycastle.org/), ML Kit and the Rounded M+ font

The full licence texts are in the app under Settings, About.
