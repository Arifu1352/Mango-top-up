import os, sys, tempfile
from cryptography.fernet import Fernet

_tmp = tempfile.mkdtemp()
os.environ["DATABASE_URL"] = f"sqlite:///{_tmp}/test.db"
os.environ["ENCRYPTION_KEY"] = Fernet.generate_key().decode()
os.environ["JWT_SECRET"] = "test-secret-not-for-production-0123456789"
os.environ["DISABLE_RATE_LIMIT"] = "1"
os.environ["ADMIN_EMAIL"] = "admin@example.com"
os.environ["ADMIN_PASSWORD"] = "TestPassword123"
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "backend"))

import pytest
from app import models as m
from app.db import SessionLocal, engine


@pytest.fixture()
def db():
    m.Base.metadata.drop_all(engine)
    m.Base.metadata.create_all(engine)
    s = SessionLocal()
    yield s
    s.close()
