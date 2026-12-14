# FairSplit

Приложение для совместного учёта расходов и расчёта долгов.

- [FairSplit-Android](FairSplit-Android/README.md) — Android-клиент на Kotlin.
- [FairSplit-Backend](FairSplit-Backend/README.md) — REST API на Spring Boot и PostgreSQL.

Открывайте проекты по отдельности. У каждого есть собственный Gradle Wrapper.
Локальные параметры задаются по образцам в каталогах приложений.

## Расчёт переводов

[debt-optimizer](debt-optimizer/README.md) собирается отдельно. Перед сборкой Android опубликуйте его в Maven Local. Используйте явный путь к проекту через -p debt-optimizer из корня FairSplit. В настройках Backend осталась ссылка на прежний вложенный каталог.
