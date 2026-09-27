# Runtime, хранение и развёртывание

Назначение — собрать и запустить единственный Java-процесс, подготовить SQLite и сохранить данные между обновлениями. Точка входа — [SchedulerApplication](../../src/main/java/com/owoke/scheduler/SchedulerApplication.java), сборка — [pom.xml](../../pom.xml), настройки — [application.properties](../../src/main/resources/application.properties).

Основные файлы: [миграции](../../src/main/resources/db/migration/), [Dockerfile](../../Dockerfile), [compose.yaml](../../compose.yaml), [deploy.yml](../../.github/workflows/deploy.yml), [.env.example](../../.env.example), Maven Wrapper. Зависимости: Java 21, Spring Boot 4.1.1, Maven, SQLite JDBC и Flyway; для production — Docker/Compose, SSH/rsync и GitHub Actions. Это значения текущего репозитория, не рекомендация обновить версии.

Интерфейсы: Maven `verify`/`spring-boot:run`, executable `target/scheduler-bot.jar`, Compose service `bot`, workflow push main/manual dispatch. Нет HTTP-порта и HTTP healthcheck самого приложения. Настройки перечислены в [architecture](../architecture.md#конфигурация).

Поток сборки: Maven-stage загружает зависимости, затем выполняет verify с тестами; JRE-stage получает jar и работает под UID/GID 10001. Compose монтирует ./data, читает .env, ожидает остановку до 45 с. Deploy workflow проверяет SSH/маршрут Telegram, копирует исходники, собирает образ пока старый бот работает, останавливает контейнер, копирует SQLite в backup и запускает новую версию. Worker этим workflow не публикуется.

Причина структуры: постоянный volume отделяет данные от образа, Flyway делает версию схемы явной, multi-stage исключает Maven/JDK из runtime. SSH host key проверяется через secret VPS_KNOWN_HOSTS. Существующий workflow привязан к конкретному VPS и /root/scheduler; это инфраструктурная конфигурация, не переносимая платформа.

Ограничения: deploy не проверяет успешное завершение startup/Flyway после `up -d`; `compose ps` сам по себе не доказывает работоспособность. Автоматического отката образа и схемы нет. Backup не ротируется. Простое копирование .db безопасно только после остановки всех писателей и с учётом journal/WAL; для онлайн-копии нужен SQLite backup API/утилита. Ссылки REFERENCES присутствуют, но включение foreign_keys в конфигурации не задано: не полагайтесь на них как на единственный контроль. Исторические seed-миграции смешивают схему с личным расписанием; прежние версии переписывать нельзя.

Безопасное развитие: проверять миграции на новой БД и на копии предыдущей версии, делать backup до выкладки, проверять логи startup и работоспособность через отдельного тестового бота. Для автоматического rollback определить совместимость миграций назад. Не включать FK вслепую на рабочей БД: сначала проверить целостность копии и исторические миграции. Эксплуатационные команды и ручное восстановление — в [README](../../README.md).
