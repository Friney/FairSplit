# FairSplit Experiments

[Каталог признаков](src/main/resources/catalog.csv) · [Конфигурации](src/main/resources/configs)

Самостоятельное приложение Java 21. Окно Swing и CLI используют одни и те же входы, планировщик и отчёты. Все команды выполняются из корня FairSplit. Нужны исходники двух проектов для контрольных сумм. Установка PostgreSQL, Android SDK и запуск Spring не требуются.

## Сборка и запуск

PowerShell с JDK 21 в `JAVA_HOME` и `PATH`

```powershell
.\FairSplit-Backend\gradlew.bat -p debt-optimizer test --rerun-tasks
.\FairSplit-Backend\gradlew.bat -p debt-experiments :test installDist
$app='.\debt-experiments\build\install\debt-experiments\bin\debt-experiments.bat'
& $app gui
& $app run --config builtin:pilot --out debt-experiments/runs/my-pilot --headless
```

Linux x64, с java 21 в PATH

```bash
bash FairSplit-Backend/gradlew -p debt-optimizer test --rerun-tasks
bash FairSplit-Backend/gradlew -p debt-experiments :test installDist
app=debt-experiments/build/install/debt-experiments/bin/debt-experiments
bash "$app" gui
bash "$app" run --config builtin:pilot --out debt-experiments/runs/linux-new --headless
```

Для общей рабочей копии в WSL добавьте к Gradle `--project-cache-dir build/linux-cache`, не компилируйте с двух ОС одновременно. Прямой запуск с одинаковым синтаксисом на обеих ОС при java 21 в PATH

```text
java "-Djava.awt.headless=true" -cp "debt-experiments/build/install/debt-experiments/lib/*" lab.Main run --config builtin:pilot --out "debt-experiments/runs/my pilot"
```

После сборки используйте следующие аргументы после `& $app` или `bash "$app"`. Новый запуск требует свободного каталога. Встроенные сценарии загружаются из JAR по имени, например `--config builtin:demo`. Свой JSON передайте через `--config путь/к/файлу.json`. Не используйте пользовательские данные.

```text
--help
generate --config builtin:demo --out debt-experiments/runs/input
compare --input debt-experiments/runs/input --algorithms all --out debt-experiments/runs/comparison
compare --input debt-experiments/runs/input/dataset.json --algorithms GREEDY,EXACT --config builtin:demo --out debt-experiments/runs/two
run --config builtin:one-factor --out debt-experiments/runs/factor
resume --input debt-experiments/runs/factor
analyze --input debt-experiments/runs/factor --out debt-experiments/runs/report
```

Для второго compare используйте базовый конфиг одного размера, например demo.json. Размер и число графов compare берёт из входа. Открыть произвольный исходный набор серии можно прямо через файл JSON в inputs или через dataset.json для первого графа. При передаче внешнего эталона используйте доверенную полную серию с той же постановкой. Принимается только доказанный результат с тем же SHA-256 упорядоченных участников и долгов. Время другой среды не импортируется. Выход 0 означает обработанную серию, включая возможные пропуски и ошибки отдельных методов, 2 — неверные аргументы или параметры, 1 — ошибка исполнения. При кооперативной остановке код 130, принудительный выход зависит от ОС.

## Методы и файлы

Параметр `--algorithms all` запускает семь методов. Для подмножества укажите идентификаторы через запятую без пробелов, например `BNB,DP`.

| Идентификатор | Метод |
|---|---|
| GREEDY | Погашение между крупнейшим должником и крупнейшим кредитором |
| EXACT | Целочисленная модель OR-Tools CP-SAT |
| GA | Генетический алгоритм |
| SA | Имитация отжига |
| BNB | Метод ветвей и границ |
| DP | Динамическое программирование по битовым маскам |
| HYBRID | [Greedy, точные пары, проверка границ и выбор BNB или SA](../debt-optimizer/README.md#hybrid) |

На вкладке «Сравнение» выберите HYBRID и бюджет в мс. Используется только P95, по умолчанию K = 1. Флажок «Калибровка BNB» запускает однократное измерение вне бюджета решения. В JSON этим параметрам соответствуют `budgetMs` и `hybridCalibration`.

```text
debt-experiments compare --input dataset.json --algorithms HYBRID --budget-ms 100 --out runs/hybrid-p95
debt-experiments compare --input dataset.json --algorithms HYBRID --budget-ms 100 --calibrate --out runs/hybrid-calibrated
```

Ключ `--forecast` удалён. Старые отчёты MEDIAN доступны через analyze. Запуск MEDIAN из конфигурации отклоняется. Резерв 5% входит в общий бюджет. Сравнивайте elapsed с budgetMs в согласованных единицах, отдельно от childStop и searchTimedOut. В raw JSON поле `diagnostics.hybrid` показывает ход выбора и источник лучшего плана. Статус TIME_LIMIT допускает наличие проверенного плана.

- [src/main/resources/configs/](src/main/resources/configs) содержит JSON-настройки генератора, методов и серий для GUI и CLI. Для быстрого запуска используйте `smoke.json` или `bnb-dp.json`. Время задаётся в миллисекундах, память в МиБ.
- [catalog.csv](src/main/resources/catalog.csv) описывает вычисляемые признаки графа и балансов, формулы и стоимость вычисления. Открывается на вкладке «Анализ». Для импорта в Excel выберите UTF-8 и разделитель «точка с запятой».
- `runs/` создаётся локально для входных данных, планов, таблиц и графиков. Новый запуск требует отдельного каталога. Для продолжения прерванной серии используйте `resume`, для повторного анализа сохранённых данных — `analyze`.

При сравнении смотрите отдельно на валидность плана, причину остановки и доказательство оптимальности. При исчерпании времени возможны как допустимый план, так и отсутствие решения.
