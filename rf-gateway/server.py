"""Internal FastAPI HTTP bridge for the containerized Linux Direwolf RF gateway.         

    Runs on internal Docker port `:8100` (never published to the host or internet).          
    Exposes:
    - GET  /health       -> Direwolf process & KISS TCP :8001 status
    - POST /decode-audio -> 48 kHz mono PCM16 / WAV -> decoded Layer 2 frames JSON
    - POST /encode-afsk  -> raw AX.25 hex -> 48 kHz mono PCM16 Bell 202 AFSK WAV           
    """ 

from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from direwolf import DirewolfConfig
from fastapi import FastAPI
from gateway import DirewolfGateway
from routes import router

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s"
)
logger = logging.getLogger("safer247.rf_gateway") 

@asynccontextmanager
async def lifespan(app: FastAPI):
    """Start Direwolf + KISS on container boot, and stop cleanly on shutdown."""
    config = DirewolfConfig.from_env()
    gateway = DirewolfGateway(config)
    gateway.start() 
    app.state.gateway = gateway
    logger.info("RF Gateway ready (UDP :%d, KISS :%d)", config.udp_audio_port, config.kiss_port)

    try: 
        yield
    finally: 
        gateway.stop()
        logger.info("RF Gateway stopped cleanly.") 

app = FastAPI(title="SAFER 247 RF Gateway", lifespan=lifespan)
app.include_router(router)
