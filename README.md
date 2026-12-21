# Бюро находок

Бюро находок принимает заявления о потерянных вещах.

Автор: Сулейманов Магомед Арсланович, группа 3П3.24

## Состав системы
 - gateway - nginx, единственный вход :8080
 - applicants-service - заявители, CRUD
 - lost-items-service - потерянные вещи, CRUD, кэш Redis, вызывает другие сервисы
 - notify-service - уведомления в лог
 - PostgreSQL 16 (volume db_data), Redis 7


## Запуск
cp .env.example .env     # и заполнить значения
docker compose up -d --build
docker compose ps

## Проверка
curl http://localhost:8080/api/applicants
curl http://localhost:8080/api/lost-items
curl http://localhost:8080/api/notifications
./script/check.sh

## Документация
Схемы C4 - docs/architecture.md, картинки - docs/*.png, конфликт - git-conflict.md.
Образы: slmnvv/lostfound-applicants:1.0, slmnvv/lostfound-lost-items:1.0, slmnvv/lostfound-notify:1.0
