# Usage Bar for Android

The usage chip from [omarchy-usage-tray](https://github.com/VeigaPunk/omarchy-usage-tray), on your phone: one app that shows how much is left on every AI provider you use, in the same white-on-gray meters.

[**Download the APK**](https://github.com/VeigaPunk/usage-bar-apk/releases/latest) · Android 8.0 or newer

<img src="docs/bar.png" width="270" alt="Nine providers, each with its meters"> <img src="docs/detail.png" width="270" alt="Mistral expanded: API budget, Vibe allowance and spend per model">

<img src="docs/widget.png" width="200" alt="Home screen widget showing Mistral">

*Screenshots use sample data.*

- Every provider in one list. Tap a row for each window, its reset, every account, and spend per model.
- A home screen widget that works like the bar: tap the meters to cycle providers.
- Underlines at 80% (light) and 95% (red). A reading older than 20 minutes is dimmed.
- Missing numbers show as `—`. Nothing is guessed.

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

You can add several accounts or keys for one provider; the app shows their average and the hottest one, as the bar does.

**Codex.** If OpenAI's page refuses the code, turn on device code sign-in under Security in your ChatGPT settings. The app uses the Codex CLI's public sign-in, so OpenAI's page says Codex, and it reads the same usage address the CLI does. OpenAI does not document that address for other apps and may change it.

**Claude and Google.** [Anthropic](https://code.claude.com/docs/en/legal-and-compliance) does not let other apps offer a Claude sign-in, and [Google](https://antigravity.google/terms) suspends Antigravity access for using its sign-in elsewhere. So the app does not sign in to either.

### Optional: numbers from your PC

If you already run omarchy-usage-tray 1.21.0 or newer, the phone can also show what its bar shows, Claude and Google included.

```bash
ai-usage pair
```

It prints a link, and a QR code if `qrencode` is installed. Scan or paste it under **Sources**, **Claude and Google**. The PC then serves its usage cache, read-only, on port 8377. If the phone cannot connect, open the port: `sudo ufw allow 8377/tcp`. While the PC's reading is fresh the app shows that one. `ai-usage unpair` stops serving and revokes every phone.

## Privacy

- No analytics, no server of ours. The app talks only to the providers you connect, and to your PC if you pair one.
- Keys and sign-ins are encrypted with a key in the Android Keystore and excluded from backups. You type passwords only on the provider's own page, in your browser.
- The PC link is TLS, and the app accepts only the certificate whose fingerprint was in the pairing link.

## Build

```bash
./gradlew testDebugUnitTest assembleRelease
```

Needs JDK 17+ and the Android SDK (platform 36). The release APK comes out unsigned.

MIT. JetBrains Mono is bundled under the [SIL Open Font License](docs/OFL.txt).
