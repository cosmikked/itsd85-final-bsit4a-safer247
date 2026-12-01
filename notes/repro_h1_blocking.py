import asyncio
import sys
import time

sys.path.insert(0, "rf-gateway")  # run from itsd85/

import httpx
from fastapi import FastAPI
from routes import router


class SlowFakeGateway:
    """Stands in for DirewolfGateway; each decode blocks for 2 s (like atest on a long WAV)."""

    def health(self):
        return {"status": "ok"}

    def decode_pcm_stream(self, pcm_bytes, flush_silence_ms=0):
        time.sleep(2.0)  # blocking, just like time.sleep / subprocess.run in gateway.py
        return []

    def decode_wav_atest(self, wav_bytes):
        time.sleep(2.0)
        return []


app = FastAPI()
app.include_router(router)
app.state.gateway = SlowFakeGateway()


async def decode_request(client, t0):
    resp = await client.post(
        "/decode-audio?mode=stream",
        content=b"\x00\x00" * 960,
        headers={"content-type": "application/octet-stream"},
    )
    print(f"decode-audio -> HTTP {resp.status_code}, answered at {time.perf_counter() - t0:.2f}s")


async def health_probe(client, t0):
    await asyncio.sleep(0.1)  # send /health 0.1 s after the decode starts
    resp = await client.get("/health")
    done = time.perf_counter() - t0
    print(f"health       -> HTTP {resp.status_code}, sent at 0.10s, answered at {done:.2f}s")


async def main():
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://rf") as client:
        t0 = time.perf_counter()
        await asyncio.gather(decode_request(client, t0), health_probe(client, t0))


asyncio.run(main())