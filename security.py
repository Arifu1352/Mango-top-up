"""Encryption, password hashing, tokens, webhook signatures.
Secrets come ONLY from server environment variables."""
import base64, hashlib, hmac, json, os, time
from cryptography.fernet import Fernet
import jwt


def _fernet() -> Fernet:
    key = os.environ.get("ENCRYPTION_KEY")
    if not key:
        raise RuntimeError("ENCRYPTION_KEY is not set (server environment only)")
    return Fernet(key.encode())


def encrypt_json(data: dict) -> str:
    return _fernet().encrypt(json.dumps(data).encode()).decode()


def decrypt_json(token: str) -> dict:
    return json.loads(_fernet().decrypt(token.encode()).decode())


def mask(value: str) -> str:
    if not value:
        return ""
    return "*" * 8 if len(value) <= 6 else value[:2] + "*" * 6 + value[-2:]


def masked_credentials(token: str | None) -> dict:
    if not token:
        return {}
    return {k: (mask(v) if isinstance(v, str) else "{...}") for k, v in decrypt_json(token).items()}


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    h = hashlib.scrypt(password.encode(), salt=salt, n=2 ** 14, r=8, p=1)
    return "scrypt$" + base64.b64encode(salt).decode() + "$" + base64.b64encode(h).decode()


def verify_password(password: str, stored: str) -> bool:
    try:
        _, s, h = stored.split("$")
        calc = hashlib.scrypt(password.encode(), salt=base64.b64decode(s), n=2 ** 14, r=8, p=1)
        return hmac.compare_digest(calc, base64.b64decode(h))
    except Exception:
        return False


def make_token(sub: str, role: str, minutes: int = 60) -> str:
    payload = {"sub": sub, "role": role, "exp": int(time.time()) + minutes * 60}
    return jwt.encode(payload, os.environ["JWT_SECRET"], algorithm="HS256")


def decode_token(token: str) -> dict:
    return jwt.decode(token, os.environ["JWT_SECRET"], algorithms=["HS256"])


def verify_signature(secret: str, body: bytes, signature: str) -> bool:
    """HMAC-SHA256 hex digest, optional 'sha256=' prefix."""
    if not secret or not signature:
        return False
    sig = signature.removeprefix("sha256=")
    expected = hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()
    return hmac.compare_digest(expected, sig)
