# home-node
Home-Node turns an Android phone into a modular, local-first API server. It is designed to be a universal hub for syncing data, receiving telemetry, and integrating external services (like WhatsApp, Telegram, or smart home devices) without relying on external cloud providers.

# Home-Node (Android)

**Local-first personal server in your pocket.**

## Core Concept
- **Plug & Play API:** A lightweight HTTP/WebSocket server running inside an Android Foreground Service.
- **Modular by Design:** Start with the Traffic Tracker (TT) module, then extend with WhatsApp parsers, Ledger sync, or any custom API.
- **Local-First:** Your data stays on your devices (Phone + PC via WSL). No third-party cloud.

## Modules
1. **TT (Traffic Tracker):** Receives `up/down` reports from a PC agent and tracks daily limits.
2. **Ledger Sync:** Receives weekly reports from WSL background workers.
3. **WhatsApp Bridge (Planned):** Local API to sync messages, parse receipts, and send notifications to PC.
4. **Home Automation (Planned):** MQTT/HTTP gateway for local smart home devices.

## Architecture
- **Server Engine:** Ktor (embedded in Android).
- **Database:** Room (SQLite) for local caching and configuration.
- **Transport:** HTTP/REST (JSON) + WebSockets for real-time updates.
- **Security:** Token-based authentication for all incoming requests.

## Status
🚧 **Early Development** (Starting with the TT module integration).

## Related Repositories
- [Traffic Tracker Android](https://github.com/dmitry-lab-git/traffic-tracker-android) — The UI client for TT.
- (PC Agent & WSL Infra — coming soon)

## Sync Recovery

Выгрузка в `home-node-linux` работает без локального сервера `8080` — кнопку **Включить сервер** для отправки нажимать не нужно.

| Симптом | Причина | Что делать |
| --- | --- | --- |
| `timeout` при отправке | Сменился `WIN_IP`, ПК в другой сети Wi-Fi или не запущен `.bat` | Проверить `ipconfig`, вписать `http://<WIN_IP>:8090` в поле URL в приложении |
| `SecurityException` при опросе | `HomeNode` поставили раньше `LedgerAndroid` или разные подписи APK | Переставить `HomeNode` после `LedgerAndroid` одной подписью |
| Пустой список при опросе | Нет записей со `status == "confirmed"` (`sent` не отдаются) | Проверить статус записи в `ledger-android` |
| `HTTP 500` от Linux | Ошибка приёма или БД на стороне `home-node-linux` | Не трогать телефон: записи остались в `confirmed`; смотреть `/tmp/home-node-linux.log` |
| Оставлено `> 0` после отправки | `conflict` по `sha256` или файл успели изменить во время отправки | Повторно опросить `Ledger` и проверить `mobile_pre_staging` |

### Смена сети без пересборки

Поле `home-node-linux URL` сохраняется в `SharedPreferences`. По умолчанию стоит `http://192.168.43.218:8090` (раздача с телефона). В домашнем Wi-Fi закрепите IP ПК по MAC в роутере и впишите его один раз.

### Аварийный канал по USB

1. В `cmd`: `adb reverse tcp:8090 tcp:8090`.
2. В поле URL в `HomeNode` временно вписать `http://127.0.0.1:8090`.
3. После возврата на Wi-Fi вернуть `http://<WIN_IP>:8090`.

## LLM Agent Context Export

- **WSL Project Path:** `/mnt/c/Users/FUJITSU-U745/AndroidStudioProjects/HomeNode/app/src/main`
- **Downloads Export Command (WSL):**
```bash
OUT="/mnt/c/Users/FUJITSU-U745/Downloads/home_node_android_context.txt"; PROJ="/mnt/c/Users/FUJITSU-U745/AndroidStudioProjects/HomeNode/app/src/main"; { find "\$PROJ" -maxdepth 5 -not -path '*/.*'; cat "PROJ/AndroidManifest.xml"; find "PROJ/java" -name "*.kt" | sort | while read -r f; do echo -e "\n--- FILE: \${f#PROJ/ ---"; cat "f"; done; } > "\(OUT" && wc -l "\)OUT"
```

## Terminal Output Rule
- **Rule:** Never print large info blocks or file dumps to terminal stdout; always redirect them to a file in `/mnt/c/Users/FUJITSU-U745/Downloads/`.

<!-- ANDROID_CLI_PATHS_START -->
## Build & ADB (WSL / Windows)

- Project dir (Windows): `C:\Users\FUJITSU-U745\AndroidStudioProjects\HomeNode`
- Project dir (WSL): `/mnt/c/Users/FUJITSU-U745/AndroidStudioProjects/HomeNode`
- JDK (`JAVA_HOME`): `C:\Program Files\Android\Android Studio\jbr`
- ADB (Windows): `C:\Users\FUJITSU-U745\AppData\Local\Android\Sdk\platform-tools\adb.exe`
- ADB (WSL): `/mnt/c/Users/FUJITSU-U745/AppData/Local/Android/Sdk/platform-tools/adb.exe`
- Debug APK: `C:\Users\FUJITSU-U745\AndroidStudioProjects\HomeNode\app\build\outputs\apk\debug\app-debug.apk`
- Package / `applicationId`: `com.dmitrylab.homenode`

```bash
# Build debug APK from WSL
cmd.exe /c "set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr&& cd /d C:\Users\FUJITSU-U745\AndroidStudioProjects\HomeNode && gradlew.bat assembleDebug"

# Check connected device and install APK directly from WSL
ADB="/mnt/c/Users/FUJITSU-U745/AppData/Local/Android/Sdk/platform-tools/adb.exe"
"$ADB" devices && "$ADB" install -r 'C:\Users\FUJITSU-U745\AndroidStudioProjects\HomeNode\app\build\outputs\apk\debug\app-debug.apk'
```
<!-- ANDROID_CLI_PATHS_END -->
