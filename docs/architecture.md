# Архитектура: Бюро находок

## 1. Что делает система
Бюро находок принимает заявления о потерянных вещах.

**Основной сценарий:** заявитель создаёт запись «потерянная вещь» → Gateway передаёт запрос в lost-items-service → сервис проверяет заявителя в applicants-service, сохраняет запись в PostgreSQL и отправляет уведомление.

## 2. C4 Level 1 – Context
```mermaid
C4Context
  title Уровень 1. Context – Бюро находок
  Person(user, "Заявитель", "Пользуется системой через браузер или приложение")
  System(sys, "Бюро находок", "Бюро находок принимает заявления о потерянных вещах.")
  System_Ext(ext, "SMS-шлюз", "Внешняя система для уведомлений")
  Rel(user, sys, "Создаёт и просматривает: потерянные вещи", "HTTPS")
  Rel(sys, ext, "Отправляет уведомления", "HTTPS")
  UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")

C4Container
  title Уровень 2. Container – Бюро находок
  Person(user, "Заявитель")
  System_Boundary(sys, "Бюро находок") {
    Container(gw, "API Gateway", "nginx 1.27", "Единая точка входа: маршруты, лимит, балансировка")
    Container(people, "applicants-service", "Java 21, Spring Boot", "Заявители: CRUD")
    Container(main, "lost-items-service", "Spring Boot, 2 экземпляра", "Потерянные вещи: CRUD, кэш")
    Container(notify, "notify-service", "Java 21, Spring Boot", "Уведомления, пишет в лог")
    ContainerDb(db, "PostgreSQL", "postgres:16", "Таблицы applicants и lost_items")
    ContainerDb(cache, "Redis", "redis:7", "Кэш списка, TTL 30 с")
  }
  System_Ext(ext, "SMS-шлюз")
  Rel(user, gw, "Запросы", "HTTP :8080")
  Rel(gw, people, "/api/applicants", "HTTP :8080")
  Rel(gw, main, "/api/lost-items", "HTTP :8080")
  Rel(main, people, "Проверяет, что заявитель существует", "HTTP :8080")
  Rel(main, notify, "POST /notify", "HTTP :8080")
  Rel(people, db, "SQL", "TCP :5432")
  Rel(main, db, "SQL", "TCP :5432")
  Rel(main, cache, "GET / SET", "TCP :6379")
  Rel(notify, ext, "Уведомление (имитация)", "HTTPS")
  UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")

C4Component
  title Уровень 3. Component – lost-items-service
  Container(gw, "API Gateway", "nginx")
  Container_Boundary(api, "lost-items-service") {
    Component(ctrl, "LostItemController", "Spring Web", "Маршруты /health и /lost-items")
    Component(jdbc, "JdbcTemplate", "Spring JDBC", "SQL-запросы к таблице")
    Component(cache, "StringRedisTemplate", "Spring Data Redis", "Кэш списка")
    Component(client, "RestClient", "Spring Web", "Вызовы других сервисов")
  }
  ContainerDb(db, "PostgreSQL", "postgres:16")
  ContainerDb(cache, "Redis", "redis:7")
  Container(people, "applicants-service", "Spring Boot")
  Container(notify, "notify-service", "Spring Boot")
  Rel(gw, ctrl, "HTTP")
  Rel(ctrl, jdbc, "Читает и пишет")
  Rel(ctrl, cache, "Проверяет кэш")
  Rel(ctrl, client, "Вызывает")
  Rel(jdbc, db, "SQL")
  Rel(cache, cache, "GET / SET")
  Rel(client, people, "GET /applicants/:id")
  Rel(client, notify, "POST /notify")
  UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")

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

## 6. Роли компонентов
| Компонент | Технология | Роль |
|---|---|---|
| API Gateway | nginx 1.27 | единая точка входа :8080, маршруты, лимит, балансировка |
| applicants-service | Java 21, Spring Boot | ...допишите сами... |
| lost-items-service | ... | ... |
| notify-service | ... | ... |
| PostgreSQL | postgres:16 | ... |
| Redis | redis:7-alpine | ... |

## 7. Почему Redis
...своими словами: что в системе «Бюро находок» читают чаще, чем меняют, и что даёт кэш...

## 8. Безопасность
...перечислите минимум 5 мер из этапа 13 и объясните каждую одной фразой...
