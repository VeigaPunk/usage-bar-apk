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

## Connect a source

Use either, or both. While the PC's reading is fresh the app shows that one, because it covers more; when the PC is off, the phone's own keys take over.

| Provider | Through your PC | Key on the phone |
|---|---|---|
| Codex, Google, Anthropic | yes | no, the sign-in lives in `omp` |
| OpenCode Go, MiniMax, omp pass | yes | yes |
| Mistral | yes, with spend per model | yes, budgets only |
| OpenDesign | yes | yes, the `controlKey` that `ai-usage login amr` saved |
| Vercel | yes, with the billing cycle | yes, AI Gateway only |

### Pair with your PC

Needs omarchy-usage-tray 1.21.0 or newer.

```bash
ai-usage pair
```

It prints a link, and a QR code if `qrencode` is installed. In the app, open **Sources** and scan or paste it. The PC then serves its usage cache, read-only, on port 8377. If the phone cannot connect, open the port: `sudo ufw allow 8377/tcp`. The link lists all of the PC's addresses, so with Tailscale on both devices it also works away from home.

`ai-usage unpair` stops serving and revokes every phone.

### Add a key

**Sources**, then **Add** next to the provider. You can add several keys for one provider; the app shows their average and the hottest one, as the bar does.

## Privacy

- No analytics, no server of ours. The app talks to your PC and to the providers you gave it keys for, and nothing else.
- Keys and the PC link are encrypted with a key in the Android Keystore and excluded from backups.
- The PC link is TLS, and the app accepts only the certificate whose fingerprint was in the pairing link.

## Build

```bash
./gradlew testDebugUnitTest assembleRelease
```

Needs JDK 17+ and the Android SDK (platform 36). The release APK comes out unsigned.

MIT. JetBrains Mono is bundled under the [SIL Open Font License](docs/OFL.txt).
