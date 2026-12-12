# Admin UI

Веб-интерфейс для просмотра процессов и ручного вмешательства. По умолчанию выключен; включается через
`ruslo.admin-ui.enabled=true`. Подключение, настройки и защита через Spring Security — в
[README модуля](https://github.com/neherim/ruslo/blob/main/ruslo-admin-ui/README.md).

## Страницы

- **Дашборд** (`/ruslo`) показывает сводку по процессам и позволяет запускать новые.
- **Список процессов** (`/ruslo/processes`) помогает найти нужный процесс с помощью фильтров.
- **Страница процесса** показывает его текущее состояние, историю и диаграмму и позволяет управлять им вручную.

## Действия

Меню Actions на странице процесса показывает все ручные действия, которые можно осуществить с процессом:

| Действие | Операция |
|---|---|
| Retry current step | `resumeFailedProcess`, для процесса в `FAILED` |
| Change state | `moveProcessToState` |
| Send message | `sendMessage`, с JSON payload, проверенным по классу payload |
| Add, edit, remove variable | `setProcessVariable`, `removeProcessVariable` |
| Set, cancel timer | `setProcessTimer`, `cancelProcessTimer`; момент — в часовом поясе браузера |

Каждое действие пишется в лог приложения с именем пользователя.

## Диаграмма процесса

Диаграмма строится по definition: состояния подписаны `ProcessState.description()` (по умолчанию имя состояния), переходы — результатом, именем
сообщения или таймером. Легенда — в [README модуля](https://github.com/neherim/ruslo/blob/main/ruslo-admin-ui/README.md#process-diagram).

Наведи указатель или переведи фокус на состояние во вкладке History, чтобы подсветить его на диаграмме.
Кнопка **Focus current state** центрирует диаграмму на текущем узле.

Вкладка истории отмечает переходы за пределами маршрутов диаграммы. На графе они показаны пунктиром, если на нём
есть оба состояния. Такой переход может произойти при ручной смене состояния или автоматически через `onGiveUp`.

Переходам с ветвлением можно задать подпись через `routes.on(outcome, target, "Подпись")` — в шагах и событиях
await. На схеме подпись заменяет имя outcome; имена сообщений и таймеры остаются видны.
Без подписи показывается имя outcome.

```java
.step(VALIDATING, validateStep, routes -> routes
    .on(Validation.VALID, RESERVING, "Проверка пройдена")
    .on(Validation.REJECTED, CANCELLED, "Проверка не пройдена"))
```
