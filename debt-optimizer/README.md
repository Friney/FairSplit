# Debt Optimizer

Единый Gradle-модуль на Java 21. [Settlement.solve](src/main/java/com/friney/settlement/Settlement.java) предоставляет Greedy, Exact (ILP через OR-Tools CP-SAT), GA, SA, BNB и DP. Тесты всех методов выполняются одной задачей test.

Из корня FairSplit в PowerShell выполните для тестов и сборки

    .\FairSplit-Backend\gradlew.bat -p debt-optimizer test build

Для публикации в Maven Local используйте

    .\FairSplit-Backend\gradlew.bat -p debt-optimizer publishToMavenLocal

В Linux используйте bash FairSplit-Backend/gradlew -p debt-optimizer с теми же задачами.
Публикуйте в окружении, в котором собираете Android.
Координаты библиотеки — `com.friney:debt-optimizer:0.1.0-SNAPSHOT`. Для всех шести методов подключайте обычную зависимость с транзитивными библиотеками. Android использует `com.friney:debt-optimizer:0.1.0-SNAPSHOT:android@jar`. Этот JAR собирается из тех же классов Java 21 и содержит только пакет `com.friney.debtoptimizer` с Greedy, валидатором и моделями.

Для BNB и DP задайте соответственно `Bnb` или `Dp` с бюджетом памяти в МиБ. EXACT по-прежнему обозначает только ILP. Проверяйте отдельно наличие плана, причину остановки и основание доказательства.
