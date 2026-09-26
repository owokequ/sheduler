# Scheduler Bot

Telegram-бот на Java, который показывает расписание, записывает дорогу в вуз и утром подсказывает, во сколько выходить. Для расчёта времени выхода не нужен платный LLM API: бот использует длительность твоих поездок.

## Что умеет

- Показывает пары на сегодня с кабинетом, типом занятия и чётностью недели.
- Регистрирует кнопку **Menu** под полем ввода Telegram со всеми командами бота.
- Отправляет morning reminder перед первой парой. По умолчанию — за 2 часа; время для конкретного дня можно задать отдельно.
- Считает время выхода: **начало первой пары − время дороги − запас до пары**.
- Записывает поездку кнопками «Вышел», «Приехал троллейбус», «Приехал поезд метро», «Я в вузе».
- Хранит личные настройки и замеры дороги отдельно для каждого пользователя. Расписание может принадлежать другому пользователю через таблицу доступа.
- Сохраняет данные в SQLite; Flyway автоматически применяет миграции при старте.

Для Артёма в базе есть начальное расписание. Его reminder включён: запас до пары 5 минут, предварительная оценка дороги 55 минут. После поездок бот берёт 80-й процентиль последних 20 подходящих замеров. Если замеров меньше пяти, добавляет ещё 5 минут.

## Stack и структура

- Java 21, Spring Boot 4.1.1, Maven
- Telegram Bot API через long polling и inline keyboard
- SQLite + JDBC + Flyway migrations

```text
src/main/java/com/owoke/scheduler/
├── timetable/   # пары, владельцы расписаний, чётность недель
├── commute/     # этапы поездок и оценка времени в пути
├── reminder/    # настройки, текст сообщения и утренняя отправка
└── telegram/    # Bot API, кнопки и состояние экранов
src/main/resources/db/migration/  # схема базы и начальные данные
```

Кнопки меняют текст одного сообщения через `editMessageText`. Введённый вручную текст остаётся в чате; после него бот создаёт новый экран. Telegram `offset` и текущий экран хранятся в базе, поэтому рестарт не сбрасывает навигацию.

Кнопка **Menu** появляется после подключения бота к Telegram. В ней доступны `/start`, `/menu`, `/today`, `/schedule`, `/add`, `/trip`, `/settings`, `/setsemester`, `/setweek`, `/help` и `/cancel`. Команда `/setsemester` принимает дату понедельника первой недели: `/setsemester 2026-08-31`. Если Telegram не удалось настроить меню из-за временного сбоя сети, бот повторит попытку через пять минут.

## Локальный запуск

1. Установи JDK 21. Maven отдельно не нужен: в проекте есть `mvnw`.
2. Получи токен бота у BotFather. Не записывай его в `application.properties` и не коммить в репозиторий.
3. Задай переменную окружения и запусти приложение.

PowerShell:

```powershell
$env:SCHEDULER_BOT_TOKEN = 'твой_токен'
.\mvnw.cmd spring-boot:run
```

Linux/macOS:

```bash
export SCHEDULER_BOT_TOKEN='твой_токен'
./mvnw spring-boot:run
```

При локальном запуске база создаётся в `scheduler.db` рядом с `pom.xml`. Напиши боту `/start`, затем используй кнопки под его сообщением. В разделе **⚙️ Настройки → ⏰ Напоминания** можно отключить рассылку, выбрать время по дням, запас до пары и ручную оценку дороги.

## Deploy на VPS с Docker

Для одного бота достаточно VPS с 1 vCPU, 2 ГБ RAM и 20–25 ГБ SSD. Удобный вариант — Ubuntu 24.04 LTS (x86-64). Нужны Docker Engine и Docker Compose plugin. Домен, webhook и открытый входящий порт боту не требуются: контейнер сам подключается к Telegram по HTTPS. На VPS запускай **один экземпляр** этого бота, иначе два long poller будут мешать друг другу.

Docker Engine и Compose plugin установи по [официальной инструкции для Ubuntu](https://docs.docker.com/engine/install/ubuntu/). Проверка на сервере: `sudo docker version` и `sudo docker compose version`.

Если проекта ещё нет на VPS, подключись к нему по SSH и создай папки:

```bash
mkdir -p ~/scheduler/data
```

Выйди из SSH командой `exit`. Затем из PowerShell в папке проекта перенеси файлы сборки и исходный код (замени `USER` и `IP` на свои):

```powershell
scp pom.xml Dockerfile compose.yaml .dockerignore .env.example USER@IP:scheduler/
scp -r src USER@IP:scheduler/
```

Локального бота сначала останови. Если он запускался через Maven, база находится в `scheduler.db`; если через Docker — в `data/scheduler.db`. Скопируй **актуальную** базу в `USER@IP:scheduler/data/scheduler.db`. Например, для варианта с Maven:

```powershell
scp scheduler.db USER@IP:scheduler/data/scheduler.db
```

Снова подключись командой `ssh USER@IP`. Дальше команды выполняются **на VPS**, в SSH-сессии:

1. Перейди в папку проекта. Создай `.env` из шаблона и впиши токен:

   ```bash
   cd ~/scheduler
   cp .env.example .env
   nano .env
   chmod 600 .env
   ```

2. Дай доступ к папке SQLite пользователю контейнера (`10001`):

   ```bash
   sudo chown -R 10001:10001 data
   ```

3. Собери и запусти:

   ```bash
   sudo docker compose up -d --build
   sudo docker compose ps
   sudo docker compose logs --tail=100 bot
   ```

Без переноса базы бот создаст новую, и накопленные поездки/правки расписания в неё не попадут. Compose монтирует `./data` в `/app/data`; база остаётся на VPS при пересборке образа. Токен берётся из `.env`, который исключён из Git и Docker build context. Если токен пустой, приложение завершит запуск с понятной ошибкой.

### Обновление и backup

После загрузки новой версии кода:

```bash
sudo docker compose up -d --build
```

Перед крупными изменениями сохрани backup SQLite. Самый простой способ:

```bash
sudo docker compose stop bot
cp data/scheduler.db data/scheduler-backup-$(date +%F).db
sudo docker compose start bot
```

Файлы `data/`, `.env` и `*.db` не добавляй в Git и не включай в Docker image.

### Автоматический deploy через GitHub Actions

Workflow лежит в `.github/workflows/deploy.yml`. Каждый push в `main` запускает обновление; его также можно запустить вручную во вкладке **Actions**. Сначала workflow проверяет SSH и исходящее соединение VPS с `api.telegram.org:443`. Если Telegram недоступен, deploy завершится ошибкой до копирования файлов и остановки контейнера. Затем GitHub Actions по SSH копирует код на VPS, собирает Docker-образ, останавливает старый контейнер, сохраняет копию SQLite и запускает новый. `.env` и `data/` на сервере не перезаписываются. Для этого проекта в workflow указан VPS `135.106.198.85` и каталог `/root/scheduler`; если IP изменится, поправь `HostName` в workflow.

**Первый раз подготовь сервер:** установи Docker по инструкции выше и `rsync` командой `apt install -y rsync`, создай `/root/scheduler/data`, перенеси туда актуальную базу, создай `/root/scheduler/.env` с `SCHEDULER_BOT_TOKEN` и выполни `chmod 600 /root/scheduler/.env`. До первого push запускать контейнер вручную необязательно.

**Создай отдельный SSH-ключ для Actions** в PowerShell на своём компьютере:

```powershell
$key = Join-Path $env:USERPROFILE '.ssh\scheduler_ci'
ssh-keygen -t ed25519 -f $key -C 'scheduler-ci'
```

Для этого ключа дважды нажми Enter, чтобы оставить passphrase пустой: workflow не может вводить её интерактивно. Добавь **публичный** ключ на VPS и проверь вход без пароля:

```powershell
Get-Content "$key.pub" | ssh root@135.106.198.85 'install -m 700 -d /root/.ssh; cat >> /root/.ssh/authorized_keys; chmod 600 /root/.ssh/authorized_keys'
ssh -i $key -o IdentitiesOnly=yes root@135.106.198.85 'echo SSH_OK'
```

На VPS в консоли провайдера получи строку проверенного host key:

```bash
awk '{print "135.106.198.85 " $1 " " $2}' /etc/ssh/ssh_host_ed25519_key.pub
```

**Сделай существующий репозиторий [`owokequ/sheduler`](https://github.com/owokequ/sheduler) приватным**: **Settings → General → Danger Zone → Change repository visibility → Make private**. Проверь, что GitHub показывает метку **Private**. Затем в **Settings → Secrets and variables → Actions** добавь два repository secrets:

| Secret | Значение |
| --- | --- |
| `VPS_SSH_KEY` | Полный текст **приватного** файла `scheduler_ci` (скопируй командой `Get-Content -Raw $key \| Set-Clipboard` в PowerShell) |
| `VPS_KNOWN_HOSTS` | Строка, выведенная командой `awk` на VPS |

Приватный ключ вставляй только в поле GitHub Secret, не в чат и не в репозиторий. Локальный `.env` и базы уже исключены через `.gitignore`.

Локальный Git-репозиторий и `origin` настроены на `https://github.com/owokequ/sheduler.git`. Первый push отправлен с пометкой `[skip ci]`, чтобы не запускать deploy до настройки VPS и secrets. После их добавления открой **Actions → Deploy bot to VPS → Run workflow** и запусти первый deploy вручную. Следующие обновления отправляй из папки проекта так:

```powershell
git add .
git commit -m "Описание изменения"
git push
```

Файлы `.env`, `scheduler.db` и `data/` в коммит не вошли. После запуска workflow открой его лог во вкладке **Actions** и дождись завершения. В дальнейшем каждый `git push` в `main` запускает обновление сам. Если сборка на VPS завершится ошибкой, старый контейнер продолжит работать; исходники уже будут скопированы для следующей попытки.

## Настройки и ограничения

| Переменная | Назначение |
| --- | --- |
| `SCHEDULER_BOT_TOKEN` | Обязательный токен Telegram-бота |
| `SPRING_DATASOURCE_URL` | JDBC URL SQLite; локально `jdbc:sqlite:scheduler.db`, в Compose `jdbc:sqlite:/app/data/scheduler.db` |

Время напоминаний и отметок показывается по Москве. После успешной отправки бот сохраняет дату, чтобы не отправлять то же напоминание повторно. Если процесс остановится между отправкой и сохранением даты, возможен повтор. Если VPS был выключен больше двух часов после запланированного времени, старое сообщение бот пропустит. Без пар и без отдельного времени для дня сообщение не отправляется.

Отметки троллейбуса и метро сохраняются для будущего анализа. Сейчас departure time считается по **общей длительности дороги**, без прогноза прибытия конкретного транспорта.

Расписание с чётными и нечётными неделями действует в пределах недель 1–18 от даты начала семестра. Перед новым семестром обнови дату и пары; бот не переносит предметы автоматически.
