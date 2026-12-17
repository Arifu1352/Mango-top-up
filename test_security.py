from app.security import (encrypt_json, decrypt_json, mask, hash_password, verify_password,
                          verify_signature, make_token, decode_token)
import hmac, hashlib


def test_encrypt_roundtrip_and_not_plaintext():
    tok = encrypt_json({"api_key": "SECRET123456"})
    assert "SECRET123456" not in tok
    assert decrypt_json(tok)["api_key"] == "SECRET123456"


def test_mask_hides_value():
    assert "SECRET" not in mask("SECRET123456")


def test_password_hash():
    h = hash_password("hello-12345")
    assert verify_password("hello-12345", h) and not verify_password("wrong", h)


def test_signature():
    body = b'{"a":1}'
    sig = hmac.new(b"k", body, hashlib.sha256).hexdigest()
    assert verify_signature("k", body, sig) and verify_signature("k", body, "sha256=" + sig)
    assert not verify_signature("k", body, "bad") and not verify_signature("k", body, "")


def test_token():
    assert decode_token(make_token("5", "user"))["sub"] == "5"
