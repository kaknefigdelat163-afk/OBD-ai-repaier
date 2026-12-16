Ты продолжаешь разработку Android-приложения RemDoc. Сборка идёт ТОЛЬКО с телефона через GitHub Actions (.github/workflows/build.yml: ubuntu-latest, JDK 17, gradle/actions/setup-gradle@v4, Gradle 8.10.2, команда gradle assembleDebug --no-daemon, артефакт app/build/outputs/apk/debug/app-debug.apk).

РЕПОЗИТОРИЙ И ИДЕНТИФИКАТОРЫ:
- GitHub (Public): kaknefigdelat163-afk/OBD-ai-repaier, ветка main.
- Gradle: namespace = "ru.obdai.scanner", applicationId = "ru.obdai.scanner", minSdk = 24, targetSdk = 35, AGP 8.7.2, Kotlin 2.0.21, Compose BOM 2024.10.01.
- Имя приложения в AndroidManifest.xml: RemDoc. Иконка: app/src/main/res/drawable/ic_launcher.png (512x512 PNG, android:icon и android:roundIcon = @drawable/ic_launcher).
- Разрешения: INTERNET, BLUETOOTH (maxSdkVersion="30"), BLUETOOTH_CONNECT.

ТОЧНЫЕ ФАЙЛЫ И СИГНАТУРЫ (пакет ru.obdai.scanner):
1. RemDocTheme.kt:
   - object RemDocColors: Background #F3F4F6, Card #FFFFFF, InputFill #F8F9FA, Border #E5E7EB, Primary #1D4ED8, Ink #18181B, Muted #6B7280, OkDot #16A34A.
   - CardRadius = 16.dp, FieldRadius = 12.dp, RemDocTheme, remDocCardColors(), remDocFieldColors().
2. Elm327Engine.kt:
   - Bluetooth Classic SPP UUID 00001101-0000-1000-8000-00805F9B34FB. Команды инициализации: ATZ, ATE0, ATL0, ATS0, ATH0, ATSP0. Суффикс 1 на PID-запросах для ускорения клонов.
   - Каталог ObdCatalog.core: load (04), coolant (05), stft_b1 (06), ltft_b1 (07), fuel_press (0A), map (0B), rpm (0C), speed (0D), timing (0E), iat (0F), maf (10), throttle (11), rail_press (23), fuel_lvl (2F), baro (33).
   - Методы Elm327Engine(device):
     * scanSnapshot(carInfo: String, durationSec: Int = 15): JSONObject
     * scanSelectedPids(carInfo: String, pidNames: List<String>, durationSec: Int): JSONObject
     * scanIgnitionOnly(carInfo: String): JSONObject
     * scanCranking(durationSec: Int = 5): JSONObject (crankPidIds = 0C, 23, 0A, 11 + повторное чтение DTC 03/07 с фильтром P0016-P0019, P033, P034, P036, P039 + oemCamDids; живых импульсов ДПРВ в OBD-II режиме 01 нет).
3. AiClient.kt:
   - Никаких API-ключей и настроек ИИ в UI (приложение готовится под массовый рынок).
   - POST на Cloudflare Worker: https://obd-ai-proxy.kaknefigdelat163.workers.dev (заголовки Connection: close, User-Agent: RemDoc/0.3).
   - Тело запроса: { symptom, history: JSONArray, snapshot: JSONObject }.
   - Ответ воркера -> data class DiagResult(summary, causes: List<CauseItem(title, text)>, nextStep: NextStepSpec(needed, buttonText, instruction, durationSec, pids), manualChecks: List<String>).
4. ResultCards.kt:
   - data class SessionStep(number: Int, label: String, result: DiagResult).
   - fun ResultCards(steps, busy, hasAdapter, onRunNextStep, onRunDemoNextStep) — свёрнутые по умолчанию кнопки "Посмотреть предварительный результат", "Посмотреть дальнейшие инструкции" (внутри кнопка доп. замера от ИИ) и "История шагов (N)".
5. RemDocHelpers.kt:
   - buildDemoSnapshot(carInfo, durationSec) на реальных замерах тестовой машины: Nissan Pathfinder R51 2.5 dCi 190 л.с. (coolant 30-52 C, rail_press гуляет с размахом ~25 бар: 244-270 / 269-294 / 300-326 бар, rpm 640-722, maf 9.85-18.78 г/с, АКБ 14.1-14.2V, плавающая ошибка P0093 с отключением педали газа до перезапуска).
   - WelcomeDialog (галочка "Больше не показывать", ключ hide_welcome) и ConnectHelpDialog (кнопка "?" в шапке).
6. MainActivity.kt:
   - SharedPreferences "remdoc_prefs": hide_welcome, last_bt_addr, car_info, symptom.
   - Светлая тема, в шапке RemDoc + "Демо" + "?". Компактная плашка Bluetooth со сворачиваемым списком (автовыбор по OBD/ELM/VLINK/VGATE/SCAN). Карточка с полями "Автомобиль", "Описание проблемы" (без supportingText) и Switch "Автомобиль не заводится" (двухэтапный опрос). Сырой JSON спрятан за кнопкой "Посмотреть лог". Кнопку "Скопировать лог" НЕ добавлять.

БЭКЕНД И МОНЕТИЗАЦИЯ:
- Cloudflare Worker (worker.js): секрет DEEPSEEK_API_KEY, переменная AI_MODEL (по умолчанию deepseek-flash, для сложных случаев обсуждали deepseek-v4-pro). URL: https://api.deepseek.com/chat/completions с response_format: { type: "json_object" }.
- Стиль ответа воркера: ТОЛЬКО по-русски, без английских слов (кроме кодов вида P0093), без звёздочек/Markdown, кПа переводить в бары, объяснять просто и по делу.
- Сеть в РФ: *.workers.dev может рваться по TLS без VPN (ошибка connection closed); к релизу нужен свой домен или прокси в РФ.
- Экономика: 1 базовая диагностика ~0.17-0.34 руб., глубокая ~1.20-2.40 руб.; в планах Rewarded-реклама через РСЯ.

ПРАВИЛА ОБЩЕНИЯ В ЭТОМ ЧАТЕ:
- Пользователь работает с телефона: не выдавать огромные блоки кода длиннее ~3000 символов (экран их режет).
- Сначала обсуждать правки, не переписывать код на каждое сообщение, пока пользователь не попросит собрать всё разом.
- Текущая точка: исправлен ResultCards.kt (раньше туда случайно попал текст MainActivity.kt); дальше проверяем зелёную сборку APK и тестируем кнопку "Демо" с новым JSON-ответом воркера.
ДОПОЛНИТЕЛЬНЫЕ ДЕТАЛИ ИЗ ПЕРЕПИСКИ:
- Алгоритм хеширования репозитория на GitHub оставлен по умолчанию (SHA-1). Для кэша/логов внутри приложения при необходимости использовать SHA-256, для паролей на будущем сервере — Argon2id.
- Проверка названия RemDoc: в автотеме Google Play и RuStore чисто; вне автотемы есть зарубежный сервис доступности PDF (getremdoc.com) и банковский термин во Франции (remise documentaire). Перед релизом пробить RemDoc и РемДок по классам МКТУ 9 и 42 в Роспатенте.
- Для публикации в Google Play/RuStore сменить applicationId с ru.obdai.scanner на уникальный (например, ru.remdoc.scanner).
- Монетизация и право в РФ: РСЯ (eCPM в РФ: баннер ~$0.30-0.80, interstitial ~$2-7, rewarded ~$5-15; вывод самозанятым от 3000 руб. не чаще раза в месяц; рекламный сбор 3% по 479-ФЗ). Rewarded-ролик ставить добровольно перед разбором, а не при подключении к ЭБУ.
- По тестовой машине (Nissan Pathfinder R51 2.5 dCi YD25DDTi 190 л.с.): помимо P0093 и пульсации rail_press ~25 бар (244-270 при 30-31 C, 269-294 при 40 C, 300-326 бар при 52 C), плавали load (11.76-20.78%) и maf (9.85-18.78 г/с), iat показывал 0 C и 4 C, map 102-106 кПа. Ошибка не зависит от кочек и нагрузки, сбрасывается перезапуском (главные подозреваемые: клапан SCV, перелив форсунки в обратку, аварийный клапан рейки).
- План по развитию диагностики: авторазведка расширенных масок 0140/0160 и режима 09 (VIN/калибровки), заводские PID режимов 21/22 через заголовки ATSH в JSON-профилях по маркам, защита воркера токеном устройства и суточным лимитом бесплатных проверок.
