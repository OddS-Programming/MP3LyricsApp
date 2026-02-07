# Шпаргалка по Git командам

## История коммитов
- `git log` — полная история с деталями.
- `git log --oneline` — краткий вид (хэш + сообщение).
- `git log --graph --oneline --all` — граф веток.

## Вырезать файлы из ветки в ветку
1. `git checkout target-branch` — переключиться на целевую.
2. `git checkout source-branch -- path/to/files` — взять файлы.
3. `git add . && git commit -m "Сообщение"`.

## История тегов
- `git tag -l` — список всех тегов.
- `git log --tags --oneline --decorate` — история тегов.
- `git log tag-name --oneline` — история конкретного тега.

## Удаление ветки
- Локальная (безопасно): `git branch -d branch-name`.
- Локальная (принудительно): `git branch -D branch-name`.
- Удалённая: `git push origin --delete branch-name`.

## Список веток
- Локальные: `git branch` или `git branch -v`.
- Все (лок+удал): `git branch -a`.
- Только удалённые: `git branch -r`.
