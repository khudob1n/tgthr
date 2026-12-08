import argparse
import base64
import binascii
import hashlib
import hmac
import json
import math
import os
import re
import secrets
import sqlite3
import time
from contextlib import contextmanager
from datetime import date
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


MAX_PROFILE_PHOTO = 192 * 1024
LOCAL_DEMO_PHONE = "+71717171717"


class ApiError(Exception):
    def __init__(self, status, code):
        self.status = status
        self.code = code


def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


class Verification:
    def __init__(self, local, telegram=False):
        self.local = local
        self.telegram = telegram
        configured = os.environ.get("TOGETHA_LOCAL_OTP_PHONES", "")
        self.local_phones = frozenset(configured.split(",")) if configured else None
        if telegram:
            self.authorization = "Bearer " + os.environ["TELEGRAM_GATEWAY_TOKEN"]
        elif not local:
            service = os.environ["TWILIO_VERIFY_SERVICE_SID"]
            if not re.fullmatch(r"VA[0-9a-fA-F]{32}", service):
                raise ValueError("Invalid Twilio Verify service SID")
            self.url = f"https://verify.twilio.com/v2/Services/{service}"
            credentials = f'{os.environ["TWILIO_API_KEY"]}:{os.environ["TWILIO_API_SECRET"]}'
            self.authorization = "Basic " + base64.b64encode(credentials.encode()).decode()

    def request(self, route, **fields):
        request = Request(self.url + route, urlencode(fields).encode(), {
            "Authorization": self.authorization,
            "Content-Type": "application/x-www-form-urlencoded",
        })
        try:
            with urlopen(request, timeout=8) as response:
                return json.load(response)
        except HTTPError as error:
            if route == "/VerificationCheck" and error.code == 404:
                return {}
            raise ApiError(502, "sms_unavailable") from error
        except (URLError, TimeoutError) as error:
            raise ApiError(502, "sms_unavailable") from error

    def telegram_request(self, method, **fields):
        request = Request(f"https://gatewayapi.telegram.org/{method}", json.dumps(fields).encode(), {
            "Authorization": self.authorization,
            "Content-Type": "application/json",
        })
        try:
            with urlopen(request, timeout=8) as response:
                body = json.load(response)
        except (URLError, TimeoutError, ValueError) as error:
            raise ApiError(502, "telegram_unavailable") from error
        if not body.get("ok"):
            raise ApiError(502, "telegram_unavailable")
        return body["result"]

    def send_local(self, challenge):
        code = f"{secrets.randbelow(1_000_000):06d}"
        print(f"Local code for challenge {challenge}: {code}", flush=True)
        return "local:" + digest(challenge + code)

    def send(self, phone, challenge):
        if self.local:
            return self.send_local(challenge)
        if self.telegram:
            try:
                result = self.telegram_request("sendVerificationMessage", phone_number=phone, code_length=6, ttl=300)
            except ApiError as error:
                if error.code == "telegram_unavailable" and phone in (self.local_phones or ()):
                    return self.send_local(challenge)
                raise
            return "telegram:" + result["request_id"]
        return self.request("/Verifications", To=phone, Channel="sms")["sid"]

    def check(self, challenge, reference, code, phone):
        if reference.startswith("local:"):
            allowed = self.local or (self.telegram and phone in (self.local_phones or ()))
            return allowed and hmac.compare_digest(reference.removeprefix("local:"), digest(challenge + code))
        if reference.startswith("telegram:"):
            if not self.telegram:
                return False
            result = self.telegram_request(
                "checkVerificationStatus", request_id=reference.removeprefix("telegram:"), code=code,
            )
            return result.get("verification_status", {}).get("status") == "code_valid"
        if self.telegram:
            return False
        if self.local:
            return hmac.compare_digest(reference, digest(challenge + code))
        return self.request("/VerificationCheck", VerificationSid=reference, Code=code).get("status") == "approved"


class Store:
    def __init__(self, path, verification, local_demo_login=False):
        if local_demo_login and not verification.local:
            raise ValueError("Demo login requires local verification")
        self.path = path
        self.verification = verification
        self.local_demo_login = local_demo_login
        with self.connect() as db:
            db.executescript("""
                CREATE TABLE IF NOT EXISTS challenges (
                    id TEXT PRIMARY KEY, phone TEXT NOT NULL, peer TEXT NOT NULL,
                    created INTEGER NOT NULL, reference TEXT, attempts INTEGER NOT NULL DEFAULT 0,
                    used INTEGER NOT NULL DEFAULT 0
                );
                CREATE TABLE IF NOT EXISTS users (
                    id INTEGER PRIMARY KEY, phone TEXT UNIQUE NOT NULL
                );
                CREATE TABLE IF NOT EXISTS registrations (
                    user_id INTEGER PRIMARY KEY REFERENCES users(id),
                    name TEXT, sex TEXT, birth_date TEXT
                );
                CREATE TABLE IF NOT EXISTS profile_photos (
                    user_id INTEGER PRIMARY KEY REFERENCES users(id),
                    jpeg BLOB NOT NULL
                );
                CREATE TABLE IF NOT EXISTS sessions (
                    token_hash TEXT PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES users(id),
                    expires INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS locations (
                    user_id INTEGER PRIMARY KEY REFERENCES users(id), latitude REAL NOT NULL,
                    longitude REAL NOT NULL, accuracy REAL NOT NULL, updated_at INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS partner_invites (
                    code_hash TEXT PRIMARY KEY, user_id INTEGER UNIQUE NOT NULL REFERENCES users(id),
                    expires INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS partner_join_attempts (
                    user_id INTEGER PRIMARY KEY REFERENCES users(id),
                    started_at INTEGER NOT NULL,
                    attempts INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS partners (
                    user_id INTEGER PRIMARY KEY REFERENCES users(id),
                    partner_id INTEGER UNIQUE NOT NULL REFERENCES users(id)
                );
                CREATE TABLE IF NOT EXISTS live_publications (
                    user_id INTEGER PRIMARY KEY REFERENCES users(id)
                );
            """)

    @contextmanager
    def connect(self):
        db = sqlite3.connect(self.path, timeout=10)
        try:
            db.row_factory = sqlite3.Row
            db.execute("PRAGMA foreign_keys = ON")
            with db:
                yield db
        finally:
            db.close()

    def start(self, phone, peer):
        if not isinstance(phone, str) or not re.fullmatch(r"\+[1-9][0-9]{7,14}", phone):
            raise ApiError(400, "invalid_phone")
        if self.local_demo_login and phone == LOCAL_DEMO_PHONE:
            with self.connect() as db:
                db.execute("BEGIN IMMEDIATE")
                return self.create_session(db, phone, int(time.time()), registration_name="тест")
        if self.verification.local and self.verification.local_phones is not None and phone not in self.verification.local_phones:
            raise ApiError(403, "test_phone_required")
        now = int(time.time())
        challenge = secrets.token_urlsafe(24)
        with self.connect() as db:
            db.execute("BEGIN IMMEDIATE")
            db.execute("DELETE FROM challenges WHERE created <= ?", (now - 3600,))
            total, phone_count, peer_count, last = db.execute("""
                SELECT count(*), coalesce(sum(phone = ?), 0), coalesce(sum(peer = ?), 0),
                       coalesce(max(CASE WHEN phone = ? THEN created END), 0)
                FROM challenges
            """, (phone, peer, phone)).fetchone()
            if total >= 100 or phone_count >= 4 or peer_count >= 30 or last > now - 60:
                raise ApiError(429, "rate_limited")
            db.execute("INSERT INTO challenges (id, phone, peer, created) VALUES (?, ?, ?, ?)",
                       (challenge, phone, peer, now))
        reference = self.verification.send(phone, challenge)
        with self.connect() as db:
            db.execute("UPDATE challenges SET reference = ? WHERE id = ?", (reference, challenge))
        local = reference.startswith("local:")
        return {
            "challenge": challenge,
            "local": local,
            "channel": "local" if local else "telegram" if self.verification.telegram else "sms",
        }

    def verify(self, challenge, code):
        if not isinstance(challenge, str) or not isinstance(code, str) or not re.fullmatch(r"[0-9]{6}", code):
            raise ApiError(400, "invalid_code")
        now = int(time.time())
        with self.connect() as db:
            row = db.execute("""
                UPDATE challenges SET attempts = attempts + 1
                WHERE id = ? AND created > ? AND attempts < 5 AND used = 0 AND reference IS NOT NULL
                RETURNING phone, reference
            """, (challenge, now - 600)).fetchone()
        if row is None or not self.verification.check(challenge, row["reference"], code, row["phone"]):
            raise ApiError(400, "invalid_code")
        with self.connect() as db:
            updated = db.execute("UPDATE challenges SET used = 1 WHERE id = ? AND used = 0", (challenge,))
            if updated.rowcount != 1:
                raise ApiError(400, "invalid_code")
            return self.create_session(db, row["phone"], now)

    def create_session(self, db, phone, now, registration_name=None):
        token = secrets.token_urlsafe(32)
        created = db.execute("INSERT OR IGNORE INTO users (phone) VALUES (?)", (phone,))
        if created.rowcount:
            db.execute("INSERT INTO registrations (user_id, name) VALUES (?, ?)",
                       (created.lastrowid, registration_name))
        elif registration_name is not None:
            db.execute("""
                UPDATE registrations SET name = ?
                WHERE name IS NULL AND user_id = (SELECT id FROM users WHERE phone = ?)
            """, (registration_name, phone))
        user = db.execute("SELECT id FROM users WHERE phone = ?", (phone,)).fetchone()
        db.execute("DELETE FROM sessions WHERE expires <= ?", (now,))
        db.execute("INSERT INTO sessions VALUES (?, ?, ?)", (digest(token), user["id"], now + 30 * 86400))
        return {"token": token, "phone": phone}

    def authenticated(self, db, token):
        if not token:
            raise ApiError(401, "unauthorized")
        user = db.execute(
            "SELECT user_id FROM sessions WHERE token_hash = ? AND expires > ?",
            (digest(token), int(time.time())),
        ).fetchone()
        if user is None:
            raise ApiError(401, "unauthorized")
        return user["user_id"]

    def profile(self, token, details=None):
        with self.connect() as db:
            if details is not None:
                db.execute("BEGIN IMMEDIATE")
            user = self.authenticated(db, token)
            if details is not None:
                name = details.get("name")
                sex = details.get("sex")
                birth_date = details.get("birth_date")
                if not isinstance(name, str) or not 1 <= len(name.strip()) <= 60 or not name.isprintable():
                    raise ApiError(400, "invalid_name")
                if sex not in ("female", "male"):
                    raise ApiError(400, "invalid_sex")
                if not isinstance(birth_date, str) or not re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}", birth_date):
                    raise ApiError(400, "invalid_birth_date")
                try:
                    birthday = date.fromisoformat(birth_date)
                except ValueError as error:
                    raise ApiError(400, "invalid_birth_date") from error
                if birthday > date.today():
                    raise ApiError(400, "invalid_birth_date")
                db.execute("""
                    INSERT INTO registrations (user_id, name, sex, birth_date) VALUES (?, ?, ?, ?)
                    ON CONFLICT(user_id) DO UPDATE SET
                        name = excluded.name, sex = excluded.sex, birth_date = excluded.birth_date
                    WHERE registrations.name IS NULL
                """, (user, name.strip(), sex, birth_date))
            row = db.execute("""
                SELECT phone, name, sex, registrations.user_id AS registration_id
                FROM users LEFT JOIN registrations ON registrations.user_id = users.id
                WHERE users.id = ?
            """, (user,)).fetchone()
            return {
                "phone": row["phone"],
                "name": row["name"],
                "sex": row["sex"],
                "registration_required": row["registration_id"] is not None and row["name"] is None,
            }

    def partner_profile(self, token):
        with self.connect() as db:
            user = self.authenticated(db, token)
            row = db.execute("""
                SELECT registrations.name, profile_photos.jpeg
                FROM partners
                JOIN users AS member ON member.id = partners.user_id
                JOIN users AS counterpart ON counterpart.id = partners.partner_id
                LEFT JOIN registrations ON registrations.user_id = partners.partner_id
                LEFT JOIN profile_photos ON profile_photos.user_id = partners.partner_id
                WHERE partners.user_id = ? AND member.phone != ? AND counterpart.phone != ?
            """, (user, LOCAL_DEMO_PHONE, LOCAL_DEMO_PHONE)).fetchone()
            if row is None:
                return {"name": None, "photo": None}
            return {
                "name": row["name"],
                "photo": base64.b64encode(row["jpeg"]).decode("ascii") if row["jpeg"] else None,
            }

    def profile_photo(self, method, token, body=None):
        with self.connect() as db:
            if method != "GET":
                db.execute("BEGIN IMMEDIATE")
            user = self.authenticated(db, token)
            if method == "PUT":
                encoded = body.get("photo")
                try:
                    photo = base64.b64decode(encoded, validate=True) if isinstance(encoded, str) else b""
                except (ValueError, binascii.Error) as error:
                    raise ApiError(400, "invalid_photo") from error
                if not (4 <= len(photo) <= MAX_PROFILE_PHOTO
                        and photo.startswith(b"\xff\xd8\xff") and photo.endswith(b"\xff\xd9")):
                    raise ApiError(400, "invalid_photo")
                db.execute("""
                    INSERT INTO profile_photos (user_id, jpeg) VALUES (?, ?)
                    ON CONFLICT(user_id) DO UPDATE SET jpeg = excluded.jpeg
                """, (user, photo))
            elif method == "DELETE":
                db.execute("DELETE FROM profile_photos WHERE user_id = ?", (user,))
            row = db.execute("SELECT jpeg FROM profile_photos WHERE user_id = ?", (user,)).fetchone()
            return {"photo": base64.b64encode(row["jpeg"]).decode("ascii") if row else None}

    def location(self, method, token, body):
        with self.connect() as db:
            if method == "PUT":
                db.execute("BEGIN IMMEDIATE")
            user = self.authenticated(db, token)
            if method == "GET":
                loc = db.execute("""
                    SELECT latitude, longitude, accuracy, updated_at FROM locations WHERE user_id = ?
                """, (user,)).fetchone()
                return {"location": dict(loc) if loc else None}
            self.require_real_account(db, user)
            bounds = (("latitude", -90, 90), ("longitude", -180, 180), ("accuracy", 0, 100000))
            values = []
            for name, low, high in bounds:
                value = body.get(name)
                if type(value) not in (int, float) or not low <= value <= high or not math.isfinite(value):
                    raise ApiError(400, "invalid_location")
                values.append(value)
            now = int(time.time())
            db.execute("""
                INSERT INTO locations VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET latitude = excluded.latitude, longitude = excluded.longitude,
                    accuracy = excluded.accuracy, updated_at = excluded.updated_at
            """, (user, *values, now))
            db.execute("INSERT OR IGNORE INTO live_publications VALUES (?)", (user,))
            return {"updated_at": now}

    def require_real_account(self, db, user):
        if db.execute("SELECT phone FROM users WHERE id = ?", (user,)).fetchone()["phone"] == LOCAL_DEMO_PHONE:
            raise ApiError(403, "demo_read_only")

    def limit_partner_joins(self, token):
        with self.connect() as db:
            db.execute("BEGIN IMMEDIATE")
            user = self.authenticated(db, token)
            self.require_real_account(db, user)
            now = int(time.time())
            updated = db.execute("""
                INSERT INTO partner_join_attempts VALUES (?, ?, 1)
                ON CONFLICT(user_id) DO UPDATE SET
                    started_at = CASE WHEN started_at <= ? THEN excluded.started_at ELSE started_at END,
                    attempts = CASE WHEN started_at <= ? THEN 1 ELSE attempts + 1 END
                WHERE started_at <= ? OR attempts < 10
            """, (user, now, now - 60, now - 60, now - 60))
            if updated.rowcount == 0:
                raise ApiError(429, "rate_limited")

    def partner(self, action, token, body):
        if action == "join":
            self.limit_partner_joins(token)
        with self.connect() as db:
            if action != "read":
                db.execute("BEGIN IMMEDIATE")
            user = self.authenticated(db, token)
            if action == "invite":
                self.require_real_account(db, user)
            partner = db.execute("""
                SELECT partners.partner_id FROM partners
                JOIN users AS member ON member.id = partners.user_id
                JOIN users AS counterpart ON counterpart.id = partners.partner_id
                WHERE partners.user_id = ? AND member.phone != ? AND counterpart.phone != ?
            """, (user, LOCAL_DEMO_PHONE, LOCAL_DEMO_PHONE)).fetchone()
            now = int(time.time())
            if action == "read":
                if partner is None:
                    return {"paired": False, "location": None}
                position = db.execute("""
                    SELECT latitude, longitude, accuracy, updated_at FROM locations
                    JOIN live_publications USING(user_id)
                    WHERE user_id = ? AND updated_at > ?
                """, (partner["partner_id"], now - 5 * 60)).fetchone()
                return {"paired": True, "location": dict(position) if position else None}
            if action == "stop":
                db.execute("DELETE FROM live_publications WHERE user_id = ?", (user,))
                return {"ok": True}
            if action == "unlink":
                db.execute("DELETE FROM partners WHERE user_id = ? OR partner_id = ?", (user, user))
                db.execute("DELETE FROM partner_invites WHERE user_id = ?", (user,))
                return {"paired": False}
            if db.execute("SELECT 1 FROM partners WHERE user_id = ?", (user,)).fetchone():
                raise ApiError(409, "already_paired")
            if action == "invite":
                db.execute("DELETE FROM partner_invites WHERE user_id = ? OR expires <= ?", (user, now))
                while True:
                    code = "".join(secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(6))
                    inserted = db.execute("""
                        INSERT INTO partner_invites VALUES (?, ?, ?)
                        ON CONFLICT(code_hash) DO NOTHING
                    """, (digest(code), user, now + 600))
                    if inserted.rowcount:
                        return {"code": code}
            code = body.get("code")
            if not isinstance(code, str) or not re.fullmatch(r"[A-HJ-NP-Z2-9]{6}(?:[A-HJ-NP-Z2-9]{4})?", code):
                raise ApiError(400, "invalid_invite")
            invite = db.execute("""
                SELECT user_id FROM partner_invites JOIN users ON users.id = user_id
                WHERE code_hash = ? AND expires > ? AND users.phone != ?
            """, (digest(code), now, LOCAL_DEMO_PHONE)).fetchone()
            if invite is None or invite["user_id"] == user:
                raise ApiError(400, "invalid_invite")
            owner = invite["user_id"]
            if db.execute("SELECT 1 FROM partners WHERE user_id = ?", (owner,)).fetchone():
                raise ApiError(400, "invalid_invite")
            db.executemany("INSERT INTO partners VALUES (?, ?)", [(user, owner), (owner, user)])
            db.execute("DELETE FROM partner_invites WHERE user_id IN (?, ?)", (owner, user))
            return {"paired": True}

    def logout(self, token):
        with self.connect() as db:
            db.execute("BEGIN IMMEDIATE")
            session = db.execute("SELECT user_id FROM sessions WHERE token_hash = ?", (digest(token),)).fetchone()
            if session:
                db.execute("DELETE FROM live_publications WHERE user_id = ?", (session["user_id"],))
            db.execute("DELETE FROM sessions WHERE token_hash = ?", (digest(token),))
        return {"ok": True}


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.dispatch("GET")

    def do_POST(self):
        self.dispatch("POST")

    def do_DELETE(self):
        self.dispatch("DELETE")

    def do_PUT(self):
        self.dispatch("PUT")

    def read_body(self, max_length=4096):
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if not 0 < length <= max_length:
                raise ValueError
            body = json.loads(self.rfile.read(length))
            if not isinstance(body, dict):
                raise ValueError
            return body
        except (ValueError, UnicodeError) as error:
            raise ApiError(400, "invalid_request") from error

    def update_manifest(self, filename):
        directory = self.server.updates_dir
        if directory is None:
            return {"build": 0}
        try:
            manifest = json.loads((directory / filename).read_text(encoding="utf-8"))
        except FileNotFoundError:
            return {"build": 0}
        except (OSError, ValueError) as error:
            raise ApiError(503, "update_manifest_unavailable") from error
        if not isinstance(manifest, dict):
            raise ApiError(503, "update_manifest_unavailable")
        return manifest

    def dispatch(self, method):
        store = self.server.store
        token = self.headers.get("Authorization", "").removeprefix("Bearer ")
        route = (method, self.path)
        try:
            if route == ("GET", "/health"):
                result = {"ok": True}
            elif method == "GET" and self.path in ("/updates/android.json", "/updates/ios.json"):
                result = self.update_manifest(self.path.rsplit("/", 1)[-1])
            elif route == ("POST", "/auth/start"):
                result = store.start(self.read_body().get("phone"), self.client_address[0])
            elif route == ("POST", "/auth/verify"):
                body = self.read_body()
                result = store.verify(body.get("challenge"), body.get("code"))
            elif route == ("POST", "/auth/logout"):
                result = store.logout(token)
            elif route == ("GET", "/me"):
                result = store.profile(token)
            elif route == ("PUT", "/me"):
                result = store.profile(token, self.read_body())
            elif self.path == "/me/photo" and method in ("GET", "PUT", "DELETE"):
                body = self.read_body(MAX_PROFILE_PHOTO * 4 // 3 + 64) if method == "PUT" else None
                result = store.profile_photo(method, token, body)
            elif route == ("GET", "/partner/profile"):
                result = store.partner_profile(token)
            elif route == ("GET", "/partner"):
                result = store.partner("read", token, {})
            elif route == ("POST", "/partner/invite"):
                result = store.partner("invite", token, {})
            elif route == ("POST", "/partner/join"):
                result = store.partner("join", token, self.read_body())
            elif route == ("DELETE", "/partner"):
                result = store.partner("unlink", token, {})
            elif route == ("POST", "/location/stop"):
                result = store.partner("stop", token, {})
            elif route == ("GET", "/location") or route == ("PUT", "/location"):
                result = store.location(method, token, self.read_body() if method == "PUT" else {})
            else:
                raise ApiError(404, "not_found")
            self.respond(200, result)
        except ApiError as error:
            self.respond(error.status, {"error": error.code})

    def respond(self, status, payload):
        data = json.dumps(payload).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def main():
    parser = argparse.ArgumentParser(description="Togetha Map API")
    parser.add_argument("--port", type=int, default=8766)
    parser.add_argument("--db", default="server/togetha.sqlite3")
    parser.add_argument("--updates-dir", type=Path, help="Serve android.json and ios.json manifests from this directory")
    otp = parser.add_mutually_exclusive_group()
    otp.add_argument("--local-otp", action="store_true", help="Print codes locally instead of sending them")
    otp.add_argument("--telegram-otp", action="store_true", help="Send verification codes through Telegram Gateway")
    parser.add_argument("--local-demo-login", action="store_true", help="Enable code-free login for the local demo account")
    args = parser.parse_args()
    if args.local_demo_login and not args.local_otp:
        parser.error("--local-demo-login requires --local-otp")
    os.umask(0o077)
    if args.telegram_otp and not os.environ.get("TELEGRAM_GATEWAY_TOKEN", "").strip():
        parser.error("--telegram-otp requires TELEGRAM_GATEWAY_TOKEN")
    store = Store(args.db, Verification(args.local_otp, args.telegram_otp), local_demo_login=args.local_demo_login)
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        server.store = store
        server.updates_dir = args.updates_dir
        print(f"Togetha Map API on http://127.0.0.1:{args.port}", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    main()
