"""Security utilities: password hashing, authenticated token encryption, secret redaction, and upload validation."""

import base64
import hashlib
import hmac
import os
import re
import secrets
from typing import Tuple


_SECRET_PATTERNS = [
    (re.compile(r"\b(ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9_]{20,}\b"), "[REDACTED_GITHUB_TOKEN]"),
    (re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b"), "[REDACTED_GITHUB_PAT]"),
    (re.compile(r"\bAIza[0-9A-Za-z\-_]{20,}\b"), "[REDACTED_GOOGLE_API_KEY]"),
    (re.compile(r"\bsk-(?:ant-)?[A-Za-z0-9\-_]{20,}\b"), "[REDACTED_AI_KEY]"),
    (re.compile(r"(?i)(Bearer\s+)[A-Za-z0-9\-._~+/]+=*"), r"\1[REDACTED_BEARER]"),
    (re.compile(r"(?i)(-(?:storepass|keypass)\s+)\S+"), r"\1[REDACTED_PASSWORD]"),
    (re.compile(r"(?i)((?:KEYSTORE_PASSWORD|KEY_PASSWORD|API_KEY)\s*=\s*)\S+"), r"\1[REDACTED_SECRET]"),
]

ALLOWED_EXTENSIONS = {".zip", ".html", ".htm", ".apk", ".aab"}


def redact_secrets(text: str) -> str:
    """Redact credentials, tokens, and signing passwords from logs or error messages."""
    if not text:
        return text
    result = text
    for pattern, replacement in _SECRET_PATTERNS:
        result = pattern.sub(replacement, result)
    return result


def hash_password(password: str) -> str:
    """Hash a password with a random salt using scrypt."""
    if len(password) < 6:
        raise ValueError("Password must be at least 6 characters long.")
    salt = secrets.token_bytes(16)
    derived = hashlib.scrypt(password.encode("utf-8"), salt=salt, n=16384, r=8, p=1, dklen=32)
    return f"scrypt${base64.b64encode(salt).decode('ascii')}${base64.b64encode(derived).decode('ascii')}"


def verify_password(password: str, stored_hash: str) -> bool:
    """Verify a password against a stored scrypt hash."""
    try:
        algo, salt_b64, dk_b64 = stored_hash.split("$", 2)
        if algo != "scrypt":
            return False
        salt = base64.b64decode(salt_b64)
        expected = base64.b64decode(dk_b64)
        derived = hashlib.scrypt(password.encode("utf-8"), salt=salt, n=16384, r=8, p=1, dklen=32)
        return hmac.compare_digest(derived, expected)
    except Exception:
        return False


def load_or_create_master_key(data_dir: str, env_secret: str = "") -> bytes:
    """Load master encryption key from env or a 0600 keyfile in data_dir."""
    if env_secret:
        return hashlib.sha256(env_secret.encode("utf-8")).digest()
    os.makedirs(data_dir, exist_ok=True)
    key_path = os.path.join(data_dir, ".master_key")
    if os.path.exists(key_path):
        with open(key_path, "rb") as f:
            raw = f.read()
        if len(raw) >= 32:
            return raw[:32]
    key = secrets.token_bytes(32)
    with open(key_path, "wb") as f:
        f.write(key)
    try:
        os.chmod(key_path, 0o600)
    except OSError:
        pass
    return key


class TokenCipher:
    """Authenticated symmetric cipher (SHA256-CTR + HMAC-SHA256) using Python stdlib."""

    def __init__(self, master_key: bytes):
        self._enc_key = hashlib.sha256(master_key + b":enc").digest()
        self._mac_key = hashlib.sha256(master_key + b":mac").digest()

    def _keystream(self, nonce: bytes, length: int) -> bytes:
        blocks = []
        counter = 0
        while sum(len(b) for b in blocks) < length:
            blk = hmac.new(
                self._enc_key,
                nonce + counter.to_bytes(4, "big"),
                hashlib.sha256,
            ).digest()
            blocks.append(blk)
            counter += 1
        return b"".join(blocks)[:length]

    def encrypt(self, plaintext: str) -> str:
        nonce = secrets.token_bytes(16)
        raw = plaintext.encode("utf-8")
        stream = self._keystream(nonce, len(raw))
        ciphertext = bytes(a ^ b for a, b in zip(raw, stream))
        tag = hmac.new(self._mac_key, nonce + ciphertext, hashlib.sha256).digest()
        return base64.urlsafe_b64encode(nonce + tag + ciphertext).decode("ascii")

    def decrypt(self, token: str) -> str:
        blob = base64.urlsafe_b64decode(token.encode("ascii"))
        if len(blob) < 48:
            raise ValueError("Invalid encrypted token.")
        nonce = blob[:16]
        tag = blob[16:48]
        ciphertext = blob[48:]
        expected_tag = hmac.new(self._mac_key, nonce + ciphertext, hashlib.sha256).digest()
        if not hmac.compare_digest(tag, expected_tag):
            raise ValueError("Token authentication failed.")
        stream = self._keystream(nonce, len(ciphertext))
        plaintext = bytes(a ^ b for a, b in zip(ciphertext, stream))
        return plaintext.decode("utf-8")


def validate_upload(filename: str, content: bytes, max_bytes: int) -> Tuple[bool, str]:
    """Validate uploaded file extension, size, and magic header."""
    if not filename:
        return False, "Filename is required."
    ext = os.path.splitext(filename)[1].lower()
    if ext not in ALLOWED_EXTENSIONS:
        return False, f"Unsupported file extension '{ext}'. Allowed: {', '.join(sorted(ALLOWED_EXTENSIONS))}"
    if len(content) == 0:
        return False, "Uploaded file is empty."
    if len(content) > max_bytes:
        return False, f"File exceeds maximum allowed size of {max_bytes // (1024 * 1024)} MB."
    if ext in {".zip", ".apk", ".aab"} and not content.startswith(b"PK"):
        return False, f"File '{filename}' is not a valid ZIP/APK/AAB archive (missing PK signature)."
    return True, "OK"
