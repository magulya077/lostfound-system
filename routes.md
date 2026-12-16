# Маршруты

Внешние маршруты через nginx: /api/applicants и /api/lost-items.
Внутренние маршруты приложений: /applicants и /lost-items.
Nginx удаляет префикс /api и передаёт запрос выбранному сервису.
