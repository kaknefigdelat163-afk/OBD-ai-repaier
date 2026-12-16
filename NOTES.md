Проект: RemDoc (Android-приложение автодиагностики через ELM327 Bluetooth Classic + ИИ).
Сборка: только с телефона через GitHub Actions (.github/workflows/build.yml, JDK 17, Gradle 8.10.2, assembleDebug).
Репозиторий: kaknefigdelat163-afk/OBD-ai-repaier (ветка main).
Пакет и namespace: ru.obdai.scanner, label: RemDoc, иконка: app/src/main/res/drawable/ic_launcher.png.

Файлы проекта:
- app/src/main/AndroidManifest.xml (INTERNET, BLUETOOTH maxSdkVersion 30, BLUETOOTH_CONNECT)
- app/src/main/java/ru/obdai/scanner/RemDocTheme.kt (светлая тема: фон #F3F4F6, карточки #FFFFFF, акцент #1D4ED8, точка #16A34A)
- app/src/main/java/ru/obdai/scanner/Elm327Engine.kt (PID 01, стоп-кадр 02, DTC 03/07, scanSnapshot, scanSelectedPids, scanIgnitionOnly, scanCranking с фильтром кодов ДПРВ/ДПКВ)
- app/src/main/java/ru/obdai/scanner/AiClient.kt (POST на Cloudflare Worker, без ключей и настроек ИИ в APK, передаёт symptom, history, snapshot)
- app/src/main/java/ru/obdai/scanner/ResultCards.kt (свёрнутые карточки результата, дальнейшие инструкции с кнопкой доп. замера, история шагов)
- app/src/main/java/ru/obdai/scanner/RemDocHelpers.kt (демо-снимок Pathfinder R51 2.5 dCi 190 л.с. с P0093, диалоги приветствия и подключения)
- app/src/main/java/ru/obdai/scanner/MainActivity.kt (компактная плашка Bluetooth, поля авто и проблемы, Switch незапуска, кнопка Демо и скрытый JSON-лог)

Бэкенд:
- Cloudflare Worker: https://obd-ai-proxy.kaknefigdelat163.workers.dev
- Секрет: DEEPSEEK_API_KEY, модель по умолчанию: deepseek-flash (DeepSeek API chat/completions).
- Ответ воркера: строгий JSON на чистом русском без Markdown и английских слов (summary, causes, next_step, manual_checks).
- Нюанс для РФ: домен workers.dev может резаться по TLS без VPN, для релиза нужен свой домен или прокси в РФ.

Текущий статус:
- Исправлен дубль/чужой текст в ResultCards.kt.
- Дальше: проверить зелёную сборку APK, протестировать кнопку Демо и карточки ответа, затем докручивать промпт, лимиты и монетизацию (Rewarded-реклама в РСЯ).
