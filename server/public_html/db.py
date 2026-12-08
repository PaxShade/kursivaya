# -*- coding: utf-8 -*-
import os
from contextlib import contextmanager
from pathlib import Path

import psycopg2
from psycopg2.extras import RealDictCursor

ROOT_ENV_PATH = Path(__file__).resolve().parent.parent / ".env"
_db_initialized = False


def load_root_env() -> None:
    if not ROOT_ENV_PATH.is_file():
        return
    for raw_line in ROOT_ENV_PATH.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        key = key.strip()
        value = value.strip().strip('"').strip("'")
        if key:
            os.environ[key] = value


def get_database_url() -> str:
    load_root_env()
    url = os.getenv("DATABASE_URL")
    if not url:
        raise RuntimeError(f"Не задана переменная DATABASE_URL в {ROOT_ENV_PATH}")
    return url


@contextmanager
def db_cursor(dict_cursor: bool = False):
    conn = psycopg2.connect(get_database_url())
    cursor_factory = RealDictCursor if dict_cursor else None
    try:
        with conn.cursor(cursor_factory=cursor_factory) as cur:
            yield cur
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def init_db() -> None:
    with db_cursor() as cur:
        cur.execute(
            """
            CREATE TABLE IF NOT EXISTS user_backups (
                user_key    VARCHAR(64) PRIMARY KEY,
                user_name   VARCHAR(120) NOT NULL,
                payload     JSONB NOT NULL,
                avatar_path VARCHAR(255),
                updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
            );
            """
        )


def ensure_db_initialized() -> None:
    global _db_initialized
    if _db_initialized:
        return
    init_db()
    _db_initialized = True