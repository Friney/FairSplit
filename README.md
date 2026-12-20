# FairSplit

Приложение для совместного учёта расходов и расчёта долгов.

- [FairSplit-Android](FairSplit-Android/README.md) — Android-клиент на Kotlin.
- [FairSplit-Backend](FairSplit-Backend/README.md) — REST API на Spring Boot и PostgreSQL.

Открывайте проекты по отдельности. У каждого есть собственный Gradle Wrapper.
Локальные параметры задаются по образцам в каталогах приложений.

## Расчёт переводов

[debt-optimizer](debt-optimizer/README.md) — единая библиотека Java 21 с Greedy, Exact (ILP), GA, SA, BNB и DP. [Эксперименты](debt-experiments/README.md) доступны через Swing и CLI. Перед сборкой Android опубликуйте её в Maven Local. Клиент использует JAR с классификатором `android` без OR-Tools.
