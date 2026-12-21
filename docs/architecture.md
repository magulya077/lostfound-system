# Архитектура: Бюро находок

## 1. Что делает система

Бюро находок принимает заявления о потерянных вещах.

**Основной сценарий:** заявитель создаёт запись «потерянная вещь» → Gateway передаёт запрос в `lost-items-service` → сервис проверяет заявителя в `applicants-service`, сохраняет запись в PostgreSQL и отправляет уведомление.

## 2. C4 Level 1 — Context

```mermaid
C4Context
    title Уровень 1. Context — Бюро находок

    Person(user, "Заявитель", "Пользуется системой через браузер или приложение")
    System(sys, "Бюро находок", "Принимает заявления о потерянных вещах")
    System_Ext(ext, "SMS-шлюз", "Внешняя система для уведомлений")

    Rel(user, sys, "Создаёт и просматривает потерянные вещи", "HTTPS")
    Rel(sys, ext, "Отправляет уведомления", "HTTPS")

    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")
```

## 3. C4 Level 2 — Container

```mermaid
C4Container
    title Уровень 2. Container — Бюро находок

    Person(user, "Заявитель")

    System_Boundary(sys, "Бюро находок") {
        Container(gw, "API Gateway", "nginx 1.27", "Единая точка входа: маршруты, лимиты, балансировка")
        Container(people, "applicants-service", "Java 21, Spring Boot", "Заявители: CRUD")
        Container(main, "lost-items-service", "Spring Boot, 2 экземпляра", "Потерянные вещи: CRUD, кэш")
        Container(notify, "notify-service", "Java 21, Spring Boot", "Уведомления, запись в лог")
        ContainerDb(db, "PostgreSQL", "postgres:16", "Таблицы applicants и lost_items")
        ContainerDb(cache, "Redis", "redis:7", "Кэш списка, TTL 30 с")
    }

    System_Ext(ext, "SMS-шлюз")

    Rel(user, gw, "Запросы", "HTTP :8080")
    Rel(gw, people, "/api/applicants", "HTTP :8080")
    Rel(gw, main, "/api/lost-items", "HTTP :8080")
    Rel(main, people, "Проверяет существование заявителя", "HTTP :8080")
    Rel(main, notify, "POST /notify", "HTTP :8080")
    Rel(people, db, "SQL", "TCP :5432")
    Rel(main, db, "SQL", "TCP :5432")
    Rel(main, cache, "GET / SET", "TCP :6379")
    Rel(notify, ext, "Уведомление (имитация)", "HTTPS")

    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")
```

## 4. C4 Level 3 — Component

```mermaid
C4Component
    title Уровень 3. Component — lost-items-service

    Container(gw, "API Gateway", "nginx")

    Container_Boundary(api, "lost-items-service") {
        Component(ctrl, "LostItemController", "Spring Web", "Маршруты /health и /lost-items")
        Component(jdbc, "JdbcTemplate", "Spring JDBC", "SQL-запросы к таблице")
        Component(redis, "StringRedisTemplate", "Spring Data Redis", "Кэш списка")
        Component(client, "RestClient", "Spring Web", "Вызовы других сервисов")
    }

    ContainerDb(db, "PostgreSQL", "postgres:16")
    ContainerDb(cache, "Redis", "redis:7")
    Container(people, "applicants-service", "Spring Boot")
    Container(notify, "notify-service", "Spring Boot")

    Rel(gw, ctrl, "HTTP")
    Rel(ctrl, jdbc, "Читает и пишет")
    Rel(ctrl, redis, "Проверяет кэш")
    Rel(ctrl, client, "Вызывает")
    Rel(jdbc, db, "SQL")
    Rel(redis, cache, "GET / SET")
    Rel(client, people, "GET /applicants/:id")
    Rel(client, notify, "POST /notify")

    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")
```

## 5. Путь запроса

```mermaid
sequenceDiagram
    actor U as Заявитель
    participant G as Gateway (nginx)
    participant M as lost-items-service
    participant P as applicants-service
    participant D as PostgreSQL
    participant R as Redis
    participant N as notify-service

    U->>G: POST /api/lost-items
    G->>M: POST /lost-items
    M->>P: GET /applicants/1
    P-->>M: 200 (найден)
    M->>D: INSERT INTO lost_items
    M->>R: DEL кэш списка
    M->>N: POST /notify
    M-->>G: 201 Created
    G-->>U: 201 + JSON
```

## 6. Роли компонентов

| Компонент | Технология | Роль |
|---|---|---|
| API Gateway | nginx 1.27 | Единая точка входа :8080, маршруты, лимиты, балансировка |
| applicants-service | Java 21, Spring Boot | CRUD заявителей и проверка существования заявителя по идентификатору |
| lost-items-service | Spring Boot, 2 экземпляра | CRUD потерянных вещей, кэширование списка, вызовы applicants-service и notify-service |
| notify-service | Java 21, Spring Boot | Приём уведомлений, запись в лог и имитация отправки через SMS-шлюз |
| PostgreSQL | postgres:16 | Хранение данных в таблицах applicants и lost_items |
| Redis | redis:7-alpine | Кэширование списка потерянных вещей с TTL 30 секунд |

## 7. Почему Redis

В системе «Бюро находок» список потерянных вещей (`GET /lost-items`) читают значительно чаще, чем создают, обновляют или удаляют записи. Кэширование этого списка в Redis с TTL 30 секунд даёт следующее:

- Снижение нагрузки на PostgreSQL: повторные запросы на чтение обслуживаются из памяти, а не из БД.
- Ускорение ответа: Redis отвечает за миллисекунды, что особенно заметно при частых запросах.
- Инвалидация при изменениях: при `POST`, `PUT` и `DELETE` кэш сбрасывается (`DEL`), поэтому данные остаются актуальными.
- Простота: используется один ключ `lost-items:all`, сериализация JSON и минимальная сложность.

## 8. Безопасность

- Ограничение частоты запросов: в Nginx настроен `limit_req_zone` (5 запросов в секунду с одного IP), что защищает от перегрузки и простых DoS-атак.
- Скрытие версии сервера: `server_tokens off` убирает номер версии из заголовка `Server`, затрудняя подбор эксплойтов.
- Изоляция сетей Docker: сервисы разделены на сети `frontend` и `backend`, причём `backend` объявлена как `internal: true`, поэтому БД и Redis недоступны извне.
- Параметризованные SQL-запросы: `JdbcTemplate` с плейсхолдерами `?` исключает SQL-инъекции.
- Валидация входных данных: контроллеры проверяют обязательные поля (`fullName`, `item`) и возвращают `400 Bad Request` при некорректных данных.
- Секреты через переменные окружения: пароль БД и адреса сервисов передаются через `${DB_PASSWORD}`, `${PEOPLE_URL}` и другие переменные, а не хранятся в коде.
- Ограничение памяти Redis: параметры `--maxmemory 64mb --maxmemory-policy allkeys-lru` предотвращают переполнение памяти и вытеснение ключей.
