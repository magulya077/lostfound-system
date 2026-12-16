# Архитектура C4 системы «Бюро находок»

## Контекст

```mermaid
C4Context
Person(user, "Заявитель", "Регистрирует заявление о потерянной вещи")
System(system, "Бюро находок", "Хранит заявления и фиксирует уведомления")
Rel(user, system, "Передаёт данные заявителя и вещи", "HTTP/JSON :8080")
```

## Контейнеры

```mermaid
C4Container
Person(user, "Заявитель")
System_Boundary(system, "Бюро находок") {
  Container(gateway, "API Gateway", "nginx 1.28", "Маршрутизация, лимит и балансировка")
  Container(applicants, "Заявители", "Spring Boot / Java 21", "CRUD заявителей")
  Container(items, "Потерянные вещи", "Spring Boot / Java 21 ×2", "CRUD вещей и оркестрация")
  Container(notify, "Уведомления", "Spring Boot / Java 21", "Принимает события и ведёт журнал")
  ContainerDb(pg, "База данных", "PostgreSQL 16", "Заявители и заявления")
  ContainerDb(redis, "Кэш списков", "Redis 7", "Версия и временный JSON")
}
Rel(user, gateway, "Запросы к API", "HTTP/JSON :8080")
Rel(gateway, applicants, "Маршрут заявителей", "HTTP/JSON :8080")
Rel(gateway, items, "Маршрут вещей", "HTTP/JSON :8080")
Rel(gateway, notify, "Читает журнал уведомлений", "HTTP/JSON :8080")
Rel(items, applicants, "Проверка заявителя", "HTTP/JSON :8080")
Rel(items, notify, "Событие создания", "HTTP/JSON :8080")
Rel(applicants, pg, "CRUD таблицы applicants", "JDBC/TCP :5432")
Rel(items, pg, "CRUD таблицы lost_items", "JDBC/TCP :5432")
Rel(items, redis, "Читает и обновляет кэш", "RESP/TCP :6379")
```

## Компоненты сервиса потерянных вещей

```mermaid
C4Component
Container(gateway, "API Gateway", "nginx")
Container(applicants, "Заявители", "Spring Boot")
Container(notify, "Уведомления", "Spring Boot")
ContainerDb(pg, "PostgreSQL", "SQL")
ContainerDb(redis, "Redis", "RESP")
Container_Boundary(items, "Потерянные вещи") {
  Component(controller, "LostItemsController", "Spring MVC", "Валидация, маршруты и сценарии CRUD")
  Component(jdbc, "JdbcTemplate", "Spring JDBC", "Выполняет параметризованные запросы")
  Component(client, "RestClient", "Spring HTTP", "Проверяет заявителя и отправляет событие")
  Component(cache, "RedisCache", "Java TCP", "Читает и меняет версию кэша")
}
Rel(gateway, controller, "Передаёт JSON", "HTTP :8080")
Rel(controller, jdbc, "Операции с записями", "Java")
Rel(controller, client, "Запрос и событие", "Java")
Rel(controller, cache, "GET, SETEX и INCR", "Java")
Rel(jdbc, pg, "SQL по lost_items", "JDBC/TCP :5432")
Rel(client, applicants, "GET /applicants/{id}", "HTTP :8080")
Rel(client, notify, "POST /notify", "HTTP :8080")
Rel(cache, redis, "Команды кэша", "RESP/TCP :6379")
```

## Путь запроса

POST /api/lost-items проходит через nginx в одну из двух реплик.
Контроллер проверяет поля и запрашивает заявителя по HTTP. При ответе
404 шлюз сервиса возвращает 400 клиенту. При успехе сохраняется запись
в PostgreSQL, версия кэша повышается и сервис уведомлений получает POST.
У клиента появляется HTTP 201 с созданной записью. Если уведомление
недоступно, запись остаётся в PostgreSQL, а ошибка попадает в журнал.

Два последовательных GET /api/lost-items после записи дают MISS и HIT
при доступном Redis. Кэш общий для обеих реплик. После CRUD следующая
версия отделяет старый JSON, который истекает через 20 секунд.

Шлюз слушает только loopback хоста. Все служебные порты находятся в
backend. Для реального использования с персональными данными нужны
аутентификация, авторизация и TLS.
