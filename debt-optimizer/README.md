# Debt Optimizer

Java-библиотека для расчёта переводов по долгам участников. Сборка требует JDK 21, целевая версия Java 11.

Из корня FairSplit в PowerShell выполните для тестов и сборки

    .\FairSplit-Backend\gradlew.bat -p debt-optimizer test build

Для публикации в Maven Local используйте

    .\FairSplit-Backend\gradlew.bat -p debt-optimizer publishToMavenLocal

В Linux используйте bash FairSplit-Backend/gradlew -p debt-optimizer с теми же задачами.
Публикуйте в окружении, в котором собираете Android.
Координаты библиотеки — com.friney:debt-optimizer:0.1.0-SNAPSHOT.
