# Разрешение конфликта маршрутов

Ветки feature/public-routes и feature/internal-routes изменили одну строку
в routes.md. Git остановил слияние в develop. В итоговой редакции сохранены
оба маршрута и объяснено переписывание адреса в nginx. Merge-коммит сохраняет
историю обеих веток.

```bash
git log --graph --all --oneline --decorate -- routes.md git-conflict.md
```
