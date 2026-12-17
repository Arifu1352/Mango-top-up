"""Small fixed-window rate limiter (Redis if REDIS_URL set, else in-memory)."""
import os, time
from fastapi import HTTPException, Request

_mem: dict = {}
_redis = None
if os.environ.get("REDIS_URL"):
    try:
        import redis
        _redis = redis.from_url(os.environ["REDIS_URL"])
    except Exception:
        _redis = None


def limiter(limit: int, window: int = 60):
    def dep(request: Request):
        if os.environ.get("DISABLE_RATE_LIMIT") == "1":
            return
        ident = f"rl:{request.client.host if request.client else 'x'}:{request.url.path}"
        if _redis is not None:
            try:
                n = _redis.incr(ident)
                if n == 1:
                    _redis.expire(ident, window)
                if n > limit:
                    raise HTTPException(429, "Too many requests")
                return
            except HTTPException:
                raise
            except Exception:
                pass  # fall back to memory
        bucket = int(time.time() // window)
        key = (ident, bucket)
        _mem[key] = _mem.get(key, 0) + 1
        if len(_mem) > 10000:
            _mem.clear()
        if _mem[key] > limit:
            raise HTTPException(429, "Too many requests")
    return dep
