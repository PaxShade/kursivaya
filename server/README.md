# SmartFitness Backup Server (Flask + PostgreSQL)

Сервер резервного копирования профилей, тренировок, питания, шагов, спортзалов и аватаров для Android-приложения «Умный фитнес-помощник».

## Эндпоинты REST API

- `GET /api/health` — проверка доступности сервера и подключения к PostgreSQL
- `POST /api/backup/<user_key>` — сохранение / обновление полной резервной копии (UPSERT в JSONB)
- `GET /api/backup/<user_key>` — восстановление резервной копии
- `POST /api/avatar/<user_key>` — загрузка фото профиля (`multipart/form-data`, поле `file`, до 5 МБ)
- `GET /api/avatar/<user_key>` — скачивание сохранённого фото (`image/jpeg`)

## Быстрый запуск

1. Создайте базу данных в PostgreSQL:
   ```sql
   CREATE DATABASE smart_fitness;
   ```

2. Скопируйте `.env.example` в `.env` и укажите свой пароль PostgreSQL:
   ```env
   DATABASE_URL=postgresql://postgres:ВАШ_ПАРОЛЬ@localhost:5432/smart_fitness
   PORT=5000
   ```

3. Создайте виртуальное окружение, установите зависимости и запустите сервер:

   **Windows (PowerShell):**
   ```powershell
   python -m venv .venv
   .venv\Scripts\Activate.ps1
   pip install -r requirements.txt
   python app.py
   ```

   **Linux / macOS:**
   ```bash
   python3 -m venv .venv
   source .venv/bin/activate
   pip install -r requirements.txt
   python app.py
   ```

4. Для подключения со смартфона по Wi-Fi откройте входящий TCP-порт `5000` в брандмауэре Windows (PowerShell от имени администратора):
   ```powershell
   New-NetFirewallRule -DisplayName "SmartFitness Flask 5000" -Direction Inbound -Protocol TCP -LocalPort 5000 -Action Allow
   ```

5. Проверьте работу сервера в браузере:
   `http://127.0.0.1:5000/api/health` (ожидается `{"db":"connected","status":"ok"}`).

## Проверка данных в PostgreSQL

```sql
SELECT
    user_key,
    user_name,
    payload->'profile'->>'weightKg' AS weight_kg,
    jsonb_array_length(COALESCE(payload->'sessions', '[]'::jsonb)) AS sessions_count,
    updated_at
FROM user_backups;
```
