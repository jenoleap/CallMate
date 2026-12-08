"""Persist the single-owner SQLite database between Cloud Run instances."""
from contextlib import closing, contextmanager
from functools import lru_cache
import gzip
import os
import sqlite3
import threading

from google.cloud import storage


@lru_cache(maxsize=1)
def bucket():
    return storage.Client().bucket(os.environ["CALLMATE_STATE_BUCKET"])


lock = threading.RLock()


@contextmanager
def connect(name):
    # The generation precondition also covers overlapping Cloud Run revisions.
    with lock, closing(sqlite3.connect(":memory:")) as conn:
        blob = bucket().get_blob(name)
        generation = blob.generation if blob else 0
        if blob:
            original = gzip.decompress(blob.download_as_bytes(if_generation_match=generation))
            conn.deserialize(original)
        else:
            blob = bucket().blob(name)
            conn.execute("PRAGMA user_version=0")
            original = None
        conn.row_factory = sqlite3.Row
        with conn:
            yield conn
        updated = conn.serialize()
        if updated != original:
            blob.upload_from_string(gzip.compress(updated, compresslevel=1),
                                    if_generation_match=generation,
                                    content_type="application/gzip")
