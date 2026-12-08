"""Enable private launch links alongside an already-running outbound service."""
import json
import os
import uvicorn
from fastapi import FastAPI
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from expo_launch import RUNTIME, claim

app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)

class PhoneClaim(BaseModel):
    ticket: str = Field(pattern=r"^[A-Za-z0-9_-]{43}$")
    device: str = Field(pattern=r"^[A-Za-z0-9_-]{32,100}$")

@app.post("/expo/claim")
def claim_phone(body: PhoneClaim):
    if os.environ.get("CALLMATE_HOSTED_PAIRING") == "1":
        config = {"server": os.environ["PUBLIC_BASE_URL"].rstrip("/"), "token": os.environ["APP_ACCESS_TOKEN"]}
    else:
        config = json.loads((RUNTIME/"connection.private.json").read_text())
    claim(body.ticket, body.device, config["token"])
    return JSONResponse(config, headers={"Cache-Control":"no-store"})

if __name__ == "__main__":
    uvicorn.run(app,host="127.0.0.1",port=18862,access_log=False)
