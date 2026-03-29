    -- Выполнить в БД telegram_bot_db (например: psql -U postgres -d telegram_bot_db -f src/main/resources/db/migration-fix-dialog-tables.sql)

-- Удаляем старые таблицы (порядок важен из-за FK)
DROP TABLE IF EXISTS dialog_data CASCADE;
DROP TABLE IF EXISTS user_dialog_data CASCADE;
DROP TABLE IF EXISTS user_dialogs CASCADE;

-- Hibernate создаст таблицы заново при следующем запуске приложения (ddl-auto: update).
