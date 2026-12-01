# SAFER 247 (ITSD 85 Edition)

> **Project:** SAFER 247 — An APRS Radio-Frequency Emergency Messaging and PostGIS Command Center System  
> **Target Organization:** LDRRMO San Fernando, Bukidnon  
> **Reference Specs:** [PRD.md](./PRD.md) · [BUILD_PHASES.md](./BUILD_PHASES.md)

---

## Quick Command Cheat Sheet (Phases 0–1)

### 1. Backend Python Environment (`backend/`)
Run from `C:\Projects\capstone2026\safer247\itsd85\backend`:

```powershell
# Create virtual environment (one-time)
py -3.12 -m venv .venv

# Install backend + dev tools (one-time or after pyproject.toml changes)
.\.venv\Scripts\pip.exe install -e ".[dev]"

# Lint backend code with Ruff
.\.venv\Scripts\ruff.exe check app tests

# Run backend unit tests
.\.venv\Scripts\pytest.exe -v
```

### 2. RF Gateway Linting & Unit Tests (`rf-gateway/`)
Run from `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
# Lint rf-gateway using shared Python 3.12 Ruff rules
.\backend\.venv\Scripts\ruff.exe check --config backend\pyproject.toml rf-gateway

# Run offline unit tests (no Docker required)
.\backend\.venv\Scripts\pytest.exe rf-gateway\tests\unit -v
```

### 3. Build & Test the Linux Direwolf `rf-gateway` Container (Docker Desktop)
Make sure **Docker Desktop** is running, then run from `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
# 1. Bake the Linux Direwolf + FastAPI image from rf-gateway/Dockerfile
docker build -t safer247-rf-gateway ./rf-gateway

# 2. Start the container in the background (temporarily bound to localhost:8100 for Phase 1 testing)
docker run --rm -d --name safer247-rf-gateway-test -p 127.0.0.1:8100:8100 safer247-rf-gateway

# 3. Verify /health, all 4 Android test WAVs (atest + live UDP->KISS), and TX->RX round-trip
.\backend\.venv\Scripts\python.exe rf-gateway\tests\integration\verify_roundtrip.py --base-url http://127.0.0.1:8100

# 4. (Optional) View live Direwolf + FastAPI container logs
docker logs safer247-rf-gateway-test

# 5. Stop and auto-remove the test container
docker stop safer247-rf-gateway-test
```

*(Note: In Phase 5 `compose.yaml`, `rf-gateway` port `:8100` is kept strictly internal to the Docker network and is never published to the host or internet.)*

---

## Open-Source Libraries & License Credits (Phases 0–1)

| Component | License | Role |
| --- | --- | --- |
| **Dire Wolf** (`direwolf`, `atest`) | GPL-2.0-or-later | Linux 1200-baud Bell 202 AFSK software TNC & WAV decoder |
| **`pyham_ax25`** | MIT | AX.25 Layer 2 UI frame packing & unpacking |
| **`pyham_kiss`** | MIT | KISS TCP `:8001` client protocol |
| **FastAPI** | MIT | Internal HTTP bridge (`rf-gateway/`) & REST API (`backend/`) |
| **Uvicorn** | BSD-3-Clause | ASGI server |
| **Pytest / pytest-cov** | MIT | Automated test suite |
| **Ruff** | MIT | Python linter |

---

*(Additional sections — Live URL, API Docs, Demo Accounts, `docker compose` stack, and Backup/Restore — will be added as Phases 2–6 are completed.)*
