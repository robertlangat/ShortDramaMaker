from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.config import get_settings
from app.db import SessionLocal
from app.providers.base import ProviderError
from app.routers import account, admin, generation, projects, webhooks


@asynccontextmanager
async def lifespan(app: FastAPI):
    logging.basicConfig(level=get_settings().log_level)
    if get_settings().app_env != "test":
        from app.services.seed import seed_templates

        db = SessionLocal()
        try:
            seed_templates(db)
        except Exception:  # noqa: BLE001 - DB may not be migrated yet
            logging.getLogger(__name__).warning("template seed skipped (run migrations)")
        finally:
            db.close()
    yield


def create_app() -> FastAPI:
    s = get_settings()
    app = FastAPI(title="Short Drama Maker API", version="1.0.0", lifespan=lifespan,
                  docs_url="/docs" if s.app_env != "production" else None)
    app.add_middleware(CORSMiddleware, allow_origins=s.cors_origin_list, allow_credentials=True,
                       allow_methods=["*"], allow_headers=["*"])
    for r in (generation.router, projects.router, account.router, admin.router,
              webhooks.router):
        app.include_router(r)

    @app.exception_handler(ProviderError)
    async def provider_error(_: Request, exc: ProviderError):
        return JSONResponse(status_code=503 if exc.transient else 422,
                            content={"detail": str(exc)})

    @app.get("/healthz")
    def health():
        return {"status": "ok", "generation_mode": s.generation_mode}

    return app


app = create_app()
