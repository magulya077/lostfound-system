# Бюро находок

Учебный проект по дисциплине «Введение в DevSecOps» для группы 3П3.24.
Заявитель регистрирует потерю, а сервис вещей проверяет заявителя,
сохраняет объявление и отправляет событие в журнал уведомлений.

## Локальный запуск

Нужны Docker с Linux Engine, Compose v2 и Bash. Создайте .env из
примера и заполните DB_PASSWORD случайным локальным паролем.

```bash
cp .env.example .env
chmod 600 .env
docker compose config --quiet
docker compose up -d --build --wait --scale lost-items=2
docker compose ps
./scripts/check.sh
```

## Маршруты API

| Маршрут | Методы |
| --- | --- |
| /health | GET |
| /api/applicants и /api/applicants/{id} | GET, POST на коллекцию, PUT и DELETE по ID |
| /api/lost-items и /api/lost-items/{id} | GET, POST на коллекцию, PUT и DELETE по ID |
| /api/notifications | GET |

```bash
curl -i -H 'Content-Type: application/json' -d '{"fullName":"Тестовый заявитель","phone":"+70000000000"}' http://127.0.0.1:8080/api/applicants
# Подставьте в applicantId значение id из предыдущего ответа.
curl -i -H 'Content-Type: application/json' -d '{"applicantId":1,"item":"Рюкзак","place":"Парк","daysAgo":2,"found":false}' http://127.0.0.1:8080/api/lost-items
curl -i http://127.0.0.1:8080/api/lost-items
curl -i http://127.0.0.1:8080/api/lost-items
curl -i http://127.0.0.1:8080/api/notifications
docker compose logs notify
```

Для проверки сохранения данных создайте запись, запомните её ID и выполните
`docker compose down`, затем `docker compose up -d --wait --scale lost-items=2`.
Запрос по ID должен вернуть ту же запись из тома db_data.

## Образы реестра

Укажите в DOCKERHUB_USER свой Docker ID, войдите в Docker Hub и выполните
`docker compose build`, затем `docker compose push`. Для запуска
опубликованных образов используйте
`docker compose up -d --no-build --pull always --wait --scale lost-items=2`.

## Документация и портфолио

- [Архитектура C4](docs/architecture.md)
- [Проверки безопасности](docs/security.md)
- [Портфолио](portfolio/)
- [Разрешение конфликта Git](git-conflict.md)
