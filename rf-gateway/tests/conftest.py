"""Pytest bootstrap so tests can import `rf-gateway/` modules from any working directory."""

from __future__ import annotations

import sys
from pathlib import Path

RF_GATEWAY_DIR = Path(__file__).resolve().parents[1]
if str(RF_GATEWAY_DIR) not in sys.path:
    sys.path.insert(0, str(RF_GATEWAY_DIR))
