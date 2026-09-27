# Карта сервисов и модулей

В Java запускается один процесс. Слово «сервис» здесь обычно означает Spring-компонент, а не отдельно развёртываемое приложение.

| Модуль | Ответственность | Зависимости | Код и описание |
|---|---|---|---|
| Telegram | Входящие события, UI, отправка ответов | timetable, commute, reminder, JDBC, Bot API | [Описание](telegram.md), [код](../../src/main/java/com/owoke/scheduler/telegram/) |
| Расписание | Владельцы, пары, недели, черновики | JDBC/SQLite | [Описание](timetable.md), [код](../../src/main/java/com/owoke/scheduler/timetable/) |
| Группы | Приглашения, заявки, роли и переключение общего расписания | timetable, JDBC/SQLite, Telegram для доставки уведомлений | [Описание](group.md), [код](../../src/main/java/com/owoke/scheduler/group/) |
| Дорога | Замеры поездок и оценка времени | JDBC/SQLite | [Описание](commute.md), [код](../../src/main/java/com/owoke/scheduler/commute/) |
| Напоминания | Время отправки и выхода, настройки | timetable, commute, Telegram API client, JDBC | [Описание](reminder.md), [код](../../src/main/java/com/owoke/scheduler/reminder/) |
| Worker | Необязательный HTTPS-прокси | Cloudflare runtime, Bot API, BOT_TOKEN | [Описание](worker.md), [код](../../cloudflare-worker/worker.js) |
| Runtime и хранение | Запуск, миграции, сборка, развёртывание | Spring Boot, Flyway, SQLite, Docker, SSH | [Описание](runtime.md), [точка входа](../../src/main/java/com/owoke/scheduler/SchedulerApplication.java) |

Начните с [общей архитектуры](../architecture.md), затем прочитайте модуль, который собираетесь менять. Подтверждённые ошибки и нерешённые вопросы перечислены в [отчёте аудита](../audit.md).
