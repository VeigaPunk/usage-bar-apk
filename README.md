# Usage Bar for Android

How close you are to the cap on every AI provider you use, and when each limit resets, on one screen. It grew out of the usage chip in [omarchy-usage-tray](https://github.com/VeigaPunk/omarchy-usage-tray) and works on its own.

[**Download the APK**](https://github.com/VeigaPunk/usage-bar-apk/releases/latest) · Android 8.0 or newer

<img src="docs/home.png" width="270" alt="Seven providers: a row of level meters on top, then each provider's hottest reading and its reset"> <img src="docs/detail.png" width="270" alt="Codex in full: weekly and 5-hour limits, the hottest account, and both accounts">

<img src="docs/widget.png" width="270" alt="Home screen widget showing one provider, its reading and its meters">

*Screenshots use sample data.*

- **Every limit at a glance.** The top of the screen is a meter bridge: one group of level meters per provider, one bar per limit. A bar is blue while there is room, amber from 80% and red from 95%, and the last fifth of every bar is tinted so you can see how far a reading is from those marks.
- **The number that matters, in figures.** Each provider's row shows its hottest reading, which limit that is, and when it resets.
- **Everything else one tap away.** Every window with its reset, each account, and spend per model.
- **Room for detail when there is room.** With three providers or fewer, each one shows all its limits on the first screen.
- **A home screen widget** for one provider at a time. Tap its meters for the next provider, or its name to open the app.
- A reading older than 20 minutes is dimmed. Missing numbers show as `—`. Nothing is guessed.

The colors are Tokyo Night, the theme Omarchy starts with, and the type is JetBrains Mono.

## Connect your providers

The app works on its own. No computer is involved.

| Provider | How to connect |
|---|---|
| Codex | Sign in: enter a one-time code on OpenAI's page |
| OpenDesign | Sign in: approve on OpenDesign's page |
| OpenCode Go, MiniMax, omp pass | Paste the key. **Get a key** opens the right page |
| Mistral | Paste an API key that may read billing. Shows budgets |
| Vercel | Paste an AI Gateway key. Shows Token Pass, credit, and spend per model |
| Claude, Google Antigravity | One tap opens their own usage page |

You can add several accounts or keys for one provider; the app shows their average and the hottest one.

**Codex.** If OpenAI's page refuses the code, turn on device code sign-in under Security in your ChatGPT settings. The app uses the Codex CLI's public sign-in, so OpenAI's page says Codex, and it reads the same usage address the CLI does. OpenAI does not document that address for other apps and may change it.

**Claude and Google.** [Anthropic](https://code.claude.com/docs/en/legal-and-compliance) does not let other apps offer a Claude sign-in, and [Google](https://antigravity.google/terms) suspends Antigravity access for using its sign-in elsewhere. So the app does not sign in to either.

## Privacy

- No analytics, no server of ours. The app talks only to the providers you connect.
- Keys and sign-ins are encrypted with a key in the Android Keystore and excluded from backups. You type passwords only on the provider's own page, in your browser.

## Build

```bash
./gradlew testDebugUnitTest assembleRelease
```

Needs JDK 17+ and the Android SDK (platform 36). The release APK comes out unsigned.

## iPhone and iPad

`ios/` holds a native version for iOS 16 or newer, with the same providers, screens and rules. It has no home screen widget and refreshes only while it is open; keys and sign-ins are kept in the iOS Keychain. The `iOS` workflow tests it in a simulator and builds `usage-bar.ipa`, which you install with SideStore, AltStore or Sideloadly and your own Apple ID. With a free Apple ID the app has to be renewed every 7 days.

```bash
swift test --package-path ios/UsageCore
cd ios && xcodegen generate && open UsageBar.xcodeproj
```

MIT. JetBrains Mono is bundled under the [SIL Open Font License](docs/OFL.txt).
