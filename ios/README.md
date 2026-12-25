# Singlish Keyboard for iPhone

The iPhone version of the [Android app](../README.md), for iOS 15 and later. It uses the same Singlish rules, word lists, emoji list and fonts, straight from the Android folder, and is written in Swift with no libraries.

## What is different from Android

iOS sets these limits for every keyboard that does not come from Apple:

- **No microphone.** iOS gives a keyboard no microphone, so there is no voice typing button.
- **Password fields and phone number pads** always show Apple's keyboard. Some apps, such as banks, also refuse other keyboards.
- **Vibration and the clipboard list** work only after the user turns on *Allow Full Access*. A copied text joins the list when the list is opened, not at the moment of copying.
- The keyboard may not open its app, so themes and settings can also be changed inside the keyboard.
- Without *Allow Full Access* the keyboard can read what the app saved, but not the other way round. Learned words then stay inside the keyboard.

The keyboard has no code that uses the internet, with or without *Allow Full Access*.

## Build

On a Mac with Xcode 26 or later and [XcodeGen](https://github.com/yonaskolb/XcodeGen):

```sh
cd ios
xcodegen
open SinglishKeyboard.xcodeproj
```

Choose your team under *Signing & Capabilities* for both targets, `SinglishKeyboard` and `Keys`.

Without a Mac: every push that touches this folder runs [the workflow](../.github/workflows/ios.yml) on GitHub. It types with the real keyboard in a simulator (`tools/test.sh`) and builds an unsigned `.ipa` (`tools/ipa.sh`). Both results go to a draft release named *iOS trial*, which only people who can write to the repository see.

The `.ipa` has no signature. A tool such as AltStore or Sideloadly signs it with your own Apple Account while installing. With a free account Apple lets such an app run for 7 days, then it has to be installed again.

## Where things are

| Path | What |
| --- | --- |
| `Core` | Rules, words, typing and saved settings, without any screen. Also runs on Linux |
| `Shared` | The keyboard's look: keys, bar, lists, themes |
| `Keyboard` | The keyboard extension |
| `App` | The app: welcome, themes, settings, guide |
| `Tests`, `UITests` | Tests of the rules, and of typing in the simulator |
