# Проверка CleanTV Launcher 0.1.0

## Воспроизводимая проверка

Запустите `bash gradlew testDebugUnitTest lintDebug assembleRelease assembleDebug`. В Windows используйте `gradlew.bat`. Тесты проверяют объединение сохранённого порядка с установленными приложениями, пустое избранное, перемещение и исключение скрытых элементов, независимый порядок избранного, лимиты декодирования обоев и ошибочные размеры.

Для проверки с пультом используйте выделенный эмулятор Android, где уже установлен APK и есть как минимум два приложения в первом ряду избранного. Закройте системные подсказки первого запуска. Скрипт переводит лаунчер на передний план, посылает команды пульта, читает дерево интерфейса и проверяет возврат фокуса. Не используйте его одновременно с ручным вводом.

```powershell
.\SmokeTest.ps1 -Serial emulator-5554 -Adb "$env:ANDROID_HOME\platform-tools\adb.exe"
```

## Результаты локальной проверки

| Проверка | Результат |
| --- | --- |
| Gradle 8.14.3, JDK 21, API 35, Build Tools 37.0.0 | Собраны debug и minified release |
| JUnit 4 | 6 тестов прошли |
| Android Lint | 0 ошибок, 4 предупреждения |
| apksigner verify | Подпись v1, v2 и v3 подтверждена |
| Размер локально подписанного выпуска | 71 717 байт |
| AOSP x86_64, Android 15, 1280 × 720 | Установка, обновление поверх сборки с той же подписью и запуск прошли |
| SmokeTest.ps1 | Проверены фокус на плитках, переход на верхнюю панель, длинное OK и возврат из меню |
| Ручная проверка в эмуляторе | Просмотрены RU и EN, смена темы, перемещение плитки и отмена, удаление из избранного, переход на список приложений и экран без TV-входов |

Lint сообщает о версиях targetSdk и compileSdk, ориентации экрана на будущих Android и проверке флага динамического приёмника. На API 33 и новее используется `RECEIVER_NOT_EXPORTED`. При проверке подписи apksigner предупреждает о служебных записях META-INF в контексте старой схемы JAR. Системные входы и HDMI эмулятор не предоставляет.

## Проверка на физическом телевизоре

Перед тестами сохраните идентификатор заводского HOME, ревизию, номер сборки, API, объём памяти и режим экрана. Убедитесь, что штатный HOME доступен. Тестируйте без сброса настроек телевизора.

1. Установите APK, проверьте фокус и прокрутку при 3, 5 и 7 колонках. Проверьте длинное нажатие OK, скрытие и возврат приложений, отключение анимации, локальные обои, прозрачность баннеров, языки RU и EN. Повторите на HD, Full HD и 4K.
2. Выполните не менее пяти холодных запусков через `adb -s SERIAL shell am start -S -W -n org.cleantv.launcher/.MainActivity`. Соберите TotalTime и отдельно зафиксируйте момент доступности плиток для ввода.
3. После минуты бездействия снимите `adb -s SERIAL shell dumpsys meminfo org.cleantv.launcher`. Укажите TOTAL PSS, выбранные обои и число приложений. Повторите после прокрутки всей сетки.
4. Выполните `adb -s SERIAL shell dumpsys gfxinfo org.cleantv.launcher reset`, затем пройдите несколько рядов, откройте меню и получите `adb -s SERIAL shell dumpsys gfxinfo org.cleantv.launcher framestats`. Зафиксируйте пропуски кадров и частоту дисплея. Задержку от нажатия пульта до отображения фокуса измеряйте отдельно с помощью высокоскоростного видео.
5. Проверьте переходы в HDMI, эфирное ТВ, настройки, приложения с DRM и обратно. Сравните с исходной системой работу HDMI-CEC, ARC/eARC, HDR, декодирования, Wi-Fi, Bluetooth, USB, сна и пробуждения. Смену HOME и загрузку после перезапуска проверяйте после подтверждения штатного пути возврата.
6. Верните заводской HOME, проверьте пульт и только затем удалите тестовый APK, если он больше не нужен.

Целевые параметры на Mi TV 4A, совместимость аппаратных функций, 1 ГБ ОЗУ и особенности прошивок разных ревизий остаются непроверенными. Данные эмулятора не позволяют подтвердить эти показатели.

## English summary

The Gradle checks, six JVM tests, release signature verification and emulator D-pad smoke test passed. The test target was a landscape AOSP API 35 x86_64 virtual device, with no physical TV inputs. A real Mi TV 4A is still required for memory, latency, frame timing, boot behaviour, signal sources, DRM and hardware compatibility measurements. Record exact model, board revision, firmware, display mode and the original HOME before testing, then compare the same playback and navigation scenarios before and after the change.
