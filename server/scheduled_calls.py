import hashlib
import hmac
import os
import time
from datetime import datetime, timezone



import storage as s


def signature(job_id, due):
    tenant = s.workspace.get()
    prefix = tenant['id'] + ':' if tenant else ''
    return hmac.new(os.environ["APP_ACCESS_TOKEN"].encode(),
                    f"scheduled-call:{prefix}{job_id}:{due}".encode(), hashlib.sha256).hexdigest()


def enqueue(job_id, due):
    from google.cloud import tasks_v2
    # Cloud Tasks accepts up to 30 days ahead. Long schedules wake in stages.
    wake = min(due, int(time.time()) + 28 * 86400)
    tasks_v2.CloudTasksClient().create_task(
        parent=os.environ["CALLMATE_TASK_QUEUE"],
        task={"schedule_time": datetime.fromtimestamp(wake, timezone.utc),
              "http_request": {"http_method": tasks_v2.HttpMethod.POST,
                               "url": f"{s.public_url()}/scheduled/{job_id}/{due}",
                               "headers": {"X-Callmate-Task": signature(job_id, due)}}})
