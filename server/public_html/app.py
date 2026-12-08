# -*- coding: utf-8 -*-
import json
import re
from datetime import datetime, timezone
from pathlib import Path

from flask import Flask, jsonify, request, send_file

from db import db_cursor, ensure_db_initialized

app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 5 * 1024 * 1024  # 5 МБ

# Аватары хранятся вне public_html: /home/m/mamarobot4/uploads/avatars
AVATAR_DIR = Path(__file__).resolve().parent.parent / "uploads" / "avatars"
AVATAR_DIR.mkdir(parents=True, exist_ok=True)

USER_KEY_PATTERN = re.compile(r"^[a-zA-Z0-9_.-]{1,64}$")

try:
    ensure_db_initialized()
except Exception:
    pass


def is_valid_user_key(user_key: str) -> bool:
    return bool(USER_KEY_PATTERN.fullmatch(user_key)) and ".." not in user_key


def get_avatar_file(user_key: str) -> Path:
    return AVATAR_DIR / f"{user_key}.jpg"


def to_utc_z(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")


def is_supported_image(header: bytes) -> bool:
    return (
        header.startswith(b"\xff\xd8\xff")  # JPEG
        or header.startswith(b"\x89PNG\r\n\x1a\n")  # PNG
        or (header.startswith(b"RIFF") and header[8:12] == b"WEBP")  # WebP
    )


@app.errorhandler(413)
def file_too_large(_error):
    return jsonify({"error": "Размер файла превышает 5 МБ"}), 413


@app.route("/", methods=["GET"])
def index():
    return jsonify({"service": "SmartFitness Backup API", "status": "ok"}), 200


@app.route("/api/health", methods=["GET"])
def health():
    try:
        with db_cursor() as cur:
            cur.execute("SELECT 1;")
        return jsonify({"status": "ok", "db": "connected"}), 200
    except Exception as exc:
        return jsonify({"status": "error", "db": "disconnected", "details": str(exc)}), 503


@app.route("/api/backup/<user_key>", methods=["POST"])
def upload_backup(user_key: str):
    if not is_valid_user_key(user_key):
        return jsonify({"error": "Некорректный user_key"}), 400

    data = request.get_json(silent=True)
    profile = data.get("profile") if isinstance(data, dict) else None
    if not isinstance(profile, dict) or not profile:
        return jsonify({"error": "Некорректный формат резервной копии: отсутствует или пуст profile"}), 400

    ensure_db_initialized()

    user_name = str(profile.get("userName") or "Athlete").strip()[:120] or "Athlete"
    now_iso = to_utc_z(datetime.now(timezone.utc))

    avatar_file = get_avatar_file(user_key)
    avatar_path = str(avatar_file) if avatar_file.is_file() else None

    payload_to_save = dict(data)
    payload_to_save["userKey"] = user_key
    payload_to_save["syncedAt"] = now_iso
    if avatar_path:
        payload_to_save["hasAvatar"] = True

    with db_cursor() as cur:
        cur.execute(
            """
            INSERT INTO user_backups (user_key, user_name, payload, avatar_path, updated_at)
            VALUES (%s, %s, %s::jsonb, %s, %s)
            ON CONFLICT (user_key) DO UPDATE SET
                user_name   = EXCLUDED.user_name,
                payload     = EXCLUDED.payload,
                avatar_path = COALESCE(EXCLUDED.avatar_path, user_backups.avatar_path),
                updated_at  = EXCLUDED.updated_at;
            """,
            (
                user_key,
                user_name,
                json.dumps(payload_to_save, ensure_ascii=False),
                avatar_path,
                now_iso,
            ),
        )

    return jsonify({"status": "synced", "syncedAt": now_iso}), 200


@app.route("/api/backup/<user_key>", methods=["GET"])
def restore_backup(user_key: str):
    if not is_valid_user_key(user_key):
        return jsonify({"error": "Некорректный user_key"}), 400

    ensure_db_initialized()

    with db_cursor(dict_cursor=True) as cur:
        cur.execute(
            """
            SELECT payload, avatar_path, updated_at
            FROM user_backups
            WHERE user_key = %s;
            """,
            (user_key,),
        )
        row = cur.fetchone()

    if not row:
        return jsonify({"error": "Резервная копия не найдена"}), 404

    raw_payload = row["payload"]
    result = json.loads(raw_payload) if isinstance(raw_payload, str) else dict(raw_payload)
    result["userKey"] = user_key
    result["syncedAt"] = to_utc_z(row["updated_at"])
    result["hasAvatar"] = get_avatar_file(user_key).is_file()
    return jsonify(result), 200


@app.route("/api/avatar/<user_key>", methods=["POST"])
def upload_avatar(user_key: str):
    if not is_valid_user_key(user_key):
        return jsonify({"error": "Некорректный user_key"}), 400

    if "file" not in request.files:
        return jsonify({"error": "Не передано поле file"}), 400

    file = request.files["file"]
    if not file or not file.filename:
        return jsonify({"error": "Пустой файл"}), 400

    header = file.stream.read(12)
    file.stream.seek(0)
    if not is_supported_image(header):
        return jsonify({"error": "Поддерживаются только изображения JPEG, PNG или WebP"}), 400

    target_path = get_avatar_file(user_key)
    file.save(target_path)

    ensure_db_initialized()
    with db_cursor() as cur:
        cur.execute(
            """
            UPDATE user_backups
            SET avatar_path = %s
            WHERE user_key = %s;
            """,
            (str(target_path), user_key),
        )

    return jsonify({"status": "uploaded", "userKey": user_key}), 200


@app.route("/api/avatar/<user_key>", methods=["GET"])
def download_avatar(user_key: str):
    if not is_valid_user_key(user_key):
        return jsonify({"error": "Некорректный user_key"}), 400

    target_path = get_avatar_file(user_key)
    if not target_path.is_file():
        return jsonify({"error": "Аватар не найден"}), 404

    return send_file(target_path, mimetype="image/jpeg")