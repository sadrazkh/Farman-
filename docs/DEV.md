# Farman: developer notes

Persian voice commands for Android. Speech is recognised on the phone by Telegram's TinyASR; the text becomes a
`Command`; a `CommandHandler` carries it out after confirmation where needed.

| Module | Kind | Contains |
|---|---|---|
| `core` | JVM | shared contracts only |
| `nlu` | JVM | `PersianCommandParser`: text to `Command` |
| `ir` | JVM | air conditioner infrared encoders |
| `speech` | Android library | microphone, TinyASR through JNI, model files |
| `actions` | Android library | calls, messages, alarms, apps, device controls |
| `home` | Android library | infrared sender, Home Assistant, webhooks, stored home settings |
| `app` | Android app | Compose UI, assistant flow, settings |

Flow: `SpeechEngine.listen` -> `CommandParser.parse` -> `CommandHandler.prepare` -> confirm / choose / ask -> `PreparedAction.run`.

Tools live in `D:\AndroidDev`. In Git Bash: `source scripts/env.sh`, then for example `gradle :nlu:test`.

`source scripts/env.sh` also sets `ANDROID_SERIAL=emulator-5554`, so installs and device tests do not touch other attached emulators or phones. Set it yourself to use another device.

Device tests: `./gradlew :speech:connectedDebugAndroidTest :home:connectedDebugAndroidTest :app:connectedDebugAndroidTest` (they uninstall the app afterwards).
