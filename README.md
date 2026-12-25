# පන්හිඳ Keyboard

පන්හිඳ (Panhinda, the stylus once used to write on palm leaves) is a small, free Android keyboard for Sinhala. Type with English letters and get Sinhala: `mama gedhara yanavaa` → `මම ගෙදර යනවා`. It has no ads and no internet permission, and the APK is about 0.3 MB.

ඉංග්‍රීසි අකුරුවලින් type කරලා සිංහල ලියන්න පුළුවන්, නොමිලේ දෙන පොඩි Android keyboard එකක්. Ads නැහැ, internet අවසරයක් නැහැ.

![Welcome screen, themes and keyboards](docs/screenshots.png)

## What it does

- Singlish typing by rules for the whole Sinhala alphabet, plus a normal English layout. The app shows how to type each letter.
- Word suggestions and spelling help. It learns your own words only if you turn that on, and keeps them on the phone. You can view, delete, back up and restore them.
- Shortcuts, such as `GM` for "Good morning", and your own.
- Emoji board with all emojis of the phone in groups, skin tones on a long press, and the ones used last.
- Tools panel in the bar: key position, shortcuts, gestures, my words, themes and settings.
- Keys across the full width, at the left, middle or right, or split in two. The choice is kept apart for a phone held upright and sideways.
- Dark, light and slowly moving colour themes, or your own photo behind the keys.
- An optional row of numbers, emoji or both, a clipboard list, and a choice of Sinhala fonts for the keys.
- Voice typing through the speech service that is already on the phone.
- App texts in English and Sinhala. Android 5.0 and later.

See [PRIVACY.md](PRIVACY.md) for what the app keeps and what it does not.

## Build

You need JDK 21. There are two ways to build.

**Without the Android SDK** (this is how the releases have been built and tested so far, on Linux x86-64):

```sh
cd trial-build
../gradlew test smokeTest
```

The APK is `trial-build/build/singlish-keyboard.apk`. `test` also writes screenshots to `build/shots`. `smokeTest` runs the code taken back out of the finished APK, so run it before you share a build: shrinking once removed code that was needed.

**With Android Studio:** open the top folder. This setup has not been tried yet.

For Google Play, `../gradlew bundle` makes `trial-build/build/singlish-keyboard.aab`. It is signed with the upload key named in `upload.properties`, which has the same form as `signing.properties` below.

To sign with your own key, put `signing.properties` in the top folder. Git ignores it. Without it, a throwaway key is used, and Android will not install such a build over one signed with another key.

```properties
storeFile=my-key.jks
keyAlias=my-alias
password=my-password
```

## Where things are

| Path | What |
| --- | --- |
| `app/src/main/assets/singlish_rules.json` | The Singlish letter map |
| `app/src/main/assets/words.txt`, `words-en.txt` | Words offered as suggestions |
| `app/src/main/java/.../SinglishEngine.kt` | Turns typed letters into Sinhala |
| `app/src/main/java/.../KeyboardService.kt` | The keyboard itself |
| `app/src/main/java/.../KeyboardView.kt`, `Panel.kt` | Draws the keys and the bar above them |
| `app/src/main/res/values`, `values-si` | App texts in English and Sinhala |
| `app/src/test/resources/singlish_tests.tsv` | Singlish words and the Sinhala they must give |

## Help out

Bug reports and pull requests are welcome. The most useful things are more everyday words for `words.txt`, one word per line, and Singlish spellings that come out wrong. Please add only words you wrote yourself or that come from a source with a free licence. Run `test` and `smokeTest` before you send a change.

## Licence and credits

© 2026 MR digital.

This program is free software: you can use it, change it and share it under the [GNU General Public License version 3](LICENSE). If you share a changed version, you must share its source code under the same licence. It comes without any warranty.

The bundled Sinhala fonts are by other people and have their own licence: see [THIRD_PARTY.md](THIRD_PARTY.md).
