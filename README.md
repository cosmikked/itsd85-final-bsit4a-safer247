# SAFER 247 (ITSD 85 Edition)

> **Project:** SAFER 247 — An APRS Radio-Frequency Emergency Messaging and PostGIS Command Center System  
> **Target Organization:** LDRRMO San Fernando, Bukidnon  
> **Reference Specs:** [PRD.md](./PRD.md) · [BUILD_PHASES.md](./notes/BUILD_PHASES.md) · [Database Schema](./docs/02-architecture/database-schema.md)

---

## Quick Command Cheat Sheet (Phases 0–2)

### 1. Backend Python Environment (`backend/`)
Run from `C:\Projects\capstone2026\safer247\itsd85\backend`:

```powershell
# Create virtual environment (one-time)
py -3.12 -m venv .venv

# Install backend + dev tools (one-time or after pyproject.toml changes)
.\.venv\Scripts\pip.exe install -e ".[dev]"

# Lint backend code (including Alembic scripts) with Ruff
.\.venv\Scripts\ruff.exe check app tests alembic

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

### 4. Local PostgreSQL 17 + PostGIS Setup, Migrations & Seed (Phase 2)
Run from `C:\Projects\capstone2026\safer247\itsd85\backend` with **Docker Desktop** running:

```powershell
# 1. Start a disposable local PostgreSQL 17 + PostGIS container
#    (Mapped to localhost:5433 to avoid conflicts with any local Windows Postgres/Hyper-V port 5432)
docker run --rm -d --name safer247-postgis-dev -e POSTGRES_USER=safer247 -e POSTGRES_PASSWORD=safer247_dev_only -e POSTGRES_DB=safer247 -p 127.0.0.1:5433:5432 postgis/postgis:17-3.5-alpine

# 2. Set session-only local dev credentials (never commit real secrets)
$env:DATABASE_URL="postgresql+psycopg://safer247:safer247_dev_only@127.0.0.1:5433/safer247"
$env:SEED_ADMIN_PASSWORD="AdminDevPassword2026!"
$env:SEED_DISPATCHER_PASSWORD="DispatcherDevPassword2026!"

# 3. Apply Alembic migrations and verify zero model/schema drift
.\.venv\Scripts\alembic.exe upgrade head
.\.venv\Scripts\alembic.exe check

# 4. Run the idempotent PostGIS seed script (safe to run repeatedly)
.\.venv\Scripts\python.exe -m app.db.seed

# 5. Inspect tables & verify PostGIS ST_Contains resolves HQ (7.9186, 125.3286) to Halapitan
docker exec safer247-postgis-dev psql -U safer247 -d safer247 -c "\dt"
docker exec safer247-postgis-dev psql -U safer247 -d safer247 -c "SELECT name, psgc_code, area_km2 FROM barangays WHERE ST_Contains(boundary, ST_SetSRID(ST_MakePoint(125.3286, 7.9186), 4326));"

# 6. Stop and auto-remove the temporary dev container when finished
docker stop safer247-postgis-dev
```

---

## Open-Source Libraries & License Credits (Phases 0–2)

| Component | License | Role |
| --- | --- | --- |
| **PostgreSQL 17** | PostgreSQL License | Relational database engine |
| **PostGIS 3.5** | GPL-2.0-or-later | Spatial extension (`ST_Contains`, `ST_Distance`, GiST indexes) |
| **Dire Wolf** (`direwolf`, `atest`) | GPL-2.0-or-later | Linux 1200-baud Bell 202 AFSK software TNC & WAV decoder |
| **SQLAlchemy 2.0** | MIT | Parameterized ORM & SQL expression layer |
| **GeoAlchemy2** | MIT | PostGIS `Geometry`/`Geography` & Alembic helpers |
| **Alembic** | MIT | Versioned database schema migrations |
| **`psycopg`** | LGPL-3.0-or-later | PostgreSQL database adapter for Python |
| **Shapely** | BSD-3-Clause | Geometric object helpers |
| **Pydantic Settings** | MIT | Typed `.env` configuration loader |
| **`argon2-cffi`** | MIT | Argon2id password hashing |
| **`PyJWT`** | MIT | JSON Web Token encoding & verification |
| **`pyham_ax25`** | MIT | AX.25 Layer 2 UI frame packing & unpacking |
| **`pyham_kiss`** | MIT | KISS TCP `:8001` client protocol |
| **FastAPI** | MIT | Internal HTTP bridge (`rf-gateway/`) & REST API (`backend/`) |
| **Uvicorn** | BSD-3-Clause | ASGI server |
| **`httpx`** | BSD-3-Clause | HTTP client (`rf-gateway` bridge & `pytest` API client) |
| **`python-multipart`** | Apache-2.0 | Multipart form & audio upload parsing |
| **Pytest / pytest-cov** | MIT | Automated test suite |
| **Ruff** | MIT | Python linter |

---

*(Additional sections — Live URL, API Docs, Demo Accounts, `docker compose` stack, and Backup/Restore — will be added as Phases 3–6 are completed.)*
