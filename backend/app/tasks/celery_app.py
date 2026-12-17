from __future__ import annotations

from celery import Celery

from app.config import get_settings

s = get_settings()

celery_app = Celery("shortdramamaker", broker=s.celery_broker_url,
                    backend=s.celery_result_backend, include=["app.tasks.worker"])
celery_app.conf.update(
    task_acks_late=True,              # a worker crash re-delivers the job
    task_reject_on_worker_lost=True,
    worker_prefetch_multiplier=1,
    task_always_eager=s.celery_eager,
    task_eager_propagates=False,
    task_time_limit=60 * 60,
    task_soft_time_limit=55 * 60,
    beat_schedule={
        "recover-stale-jobs": {"task": "app.tasks.worker.recover_stale_jobs",
                               "schedule": 300.0},
        "storage-cleanup": {"task": "app.tasks.worker.storage_cleanup", "schedule": 3600.0},
    },
    timezone="UTC",
)
