# SAFER 247 (ITSD 85 Edition)

> **Project:** SAFER 247 — An APRS Radio-Frequency Emergency Messaging and PostGIS Command Center System  
> **Target Organization:** LDRRMO San Fernando, Bukidnon  
> **Reference Specs:** [PRD.md](./PRD.md) · [BUILD_PHASES.md](./notes/BUILD_PHASES.md) · [Database Schema](./docs/02-architecture/database-schema.md)

---

## Prerequisites

- **Docker Desktop** (running, for PostgreSQL 17 + PostGIS and `rf-gateway` Direwolf container)
- **Python 3.12+** (`py -3.12`)
- **Node.js 20+ & npm** (for `frontend/`)

---

## Step-by-Step Local Development Setup

### Step 1: Configure `.env` (One-Time)
Run from `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
Copy-Item .env.example .env
```

Edit `.env` and replace the `CHANGE_ME_*` placeholders for local development (never commit `.env`):
- `POSTGRES_USER=safer247`
- `POSTGRES_PASSWORD=safer247_dev_only`
- `POSTGRES_DB=safer247`
- `DATABASE_URL=postgresql+psycopg://safer247:safer247_dev_only@127.0.0.1:5433/safer247`
- `JWT_SECRET_KEY=<at-least-32-character-random-secret>`
- `SEED_ADMIN_PASSWORD=AdminDevPassword2026!`
- `SEED_DISPATCHER_PASSWORD=DispatcherDevPassword2026!`
- `RF_GATEWAY_URL=http://127.0.0.1:8100`

*(Note: `127.0.0.1:5433` and `127.0.0.1:8100` are for running FastAPI directly on Windows against local Docker containers. Inside Phase 5 Docker Compose, those hostnames use `db:5432` and `rf-gateway:8100`.)*

---

### Step 2: Pull Image & Start PostgreSQL 17 + PostGIS Container
With **Docker Desktop** running, pull the official PostGIS image and start the local database on port `5433` (avoids conflicts with any local Windows Postgres on `5432`):

```powershell
# 1. Download the pre-built PostgreSQL 17 + PostGIS image (one-time)
docker pull postgis/postgis:17-3.5-alpine

# 2. Create and start the container
docker run -d --name safer247-postgis-dev `
  -e POSTGRES_USER=safer247 `
  -e POSTGRES_PASSWORD=safer247_dev_only `
  -e POSTGRES_DB=safer247 `
  -p 127.0.0.1:5433:5432 `
  postgis/postgis:17-3.5-alpine
```

*(If the container already exists from an earlier session, run `docker start safer247-postgis-dev` instead.)*

---

### Step 3: Build & Start the `rf-gateway` Container (Direwolf + AFSK Bridge)
Run from `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
# 1. Build the Linux Direwolf + FastAPI image (one-time or after rf-gateway/ changes)
docker build -t safer247-rf-gateway ./rf-gateway

# 2. Start the container on localhost:8100
docker run -d --name safer247-rf-gateway-dev -p 127.0.0.1:8100:8100 safer247-rf-gateway
```

*(Optional: you can skip or stop `safer247-rf-gateway-dev` to test `T3` graceful offline fallback—messages queue safely and `/api/health` reports `rf_gateway: offline`.)*

---

### Step 4: Set Up Backend Python Environment, Migrate & Seed
Run from `C:\Projects\capstone2026\safer247\itsd85\backend`:

```powershell
# 1. Create virtual environment (one-time)
py -3.12 -m venv .venv

# 2. Install backend + dev dependencies (one-time or after pyproject.toml changes)
.\.venv\Scripts\pip.exe install -e ".[dev]"

# 3. Apply Alembic migrations and verify zero model/schema drift
.\.venv\Scripts\alembic.exe upgrade head

# check whether all migrations have been applied, and whether python models match the actual db tables
.\.venv\Scripts\alembic.exe check

# 4. Run the idempotent PostGIS seed script (24 barangays, 5 system types, demo accounts, sample data)
.\.venv\Scripts\python.exe -m app.db.seed
```

---

### Step 5: Run the FastAPI Backend Server
From `C:\Projects\capstone2026\safer247\itsd85\backend`:

```powershell
.\.venv\Scripts\uvicorn.exe app.main:app --reload --host 127.0.0.1 --port 8000
```

Once running:
- **Health Check:** [http://127.0.0.1:8000/api/health](http://127.0.0.1:8000/api/health)
- **OpenAPI / Swagger UI:** [http://127.0.0.1:8000/api/docs](http://127.0.0.1:8000/api/docs)

---

### Step 6: Set Up & Run the Frontend Dev Server
Open a second terminal in `C:\Projects\capstone2026\safer247\itsd85\frontend`:

```powershell
# 1. Install npm packages (one-time or after package.json changes)
npm install

# 2. Start Vite dev server on http://localhost:5173 (proxies /api/* to http://127.0.0.1:8000)
npm run dev
```

Open [http://localhost:5173](http://localhost:5173) in your browser.

---

### Step 7: Stopping or Resetting Local Containers
```powershell
# Pause/stop both containers (keeps your database data)
docker stop safer247-postgis-dev safer247-rf-gateway-dev
```

To delete the containers and images completely and start from scratch (note: removing `safer247-postgis-dev` with `-v` deletes its local dev database data, so you will need to re-run `alembic upgrade head` and `python -m app.db.seed` after recreating it):

```powershell
# 1. Stop both containers (if running)
docker stop safer247-postgis-dev safer247-rf-gateway-dev

# 2. Remove both containers and Postgres's anonymous data volume
docker rm -v safer247-postgis-dev safer247-rf-gateway-dev

# 3. Remove both images
docker rmi postgis/postgis:17-3.5-alpine safer247-rf-gateway
```

---

## Verification, Linting & Utility Commands

### Backend (`backend/`)
Run from `C:\Projects\capstone2026\safer247\itsd85\backend`:

```powershell
# Lint backend code (including Alembic scripts) with Ruff
.\.venv\Scripts\ruff.exe check app tests alembic

# Run backend tests (requires running PostGIS container & DATABASE_URL in .env)
.\.venv\Scripts\pytest.exe -v

# Export OpenAPI 3 spec to docs/03-api/openapi.yaml
.\.venv\Scripts\python.exe scripts\export_openapi.py
```

### RF Gateway (`rf-gateway/`)
Run from `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
# Lint rf-gateway using shared Python 3.12 Ruff rules
.\backend\.venv\Scripts\ruff.exe check --config backend\pyproject.toml rf-gateway

# Run offline unit tests (no Docker required)
.\backend\.venv\Scripts\pytest.exe rf-gateway\tests\unit -v

# Verify /health, 4 Android test WAVs, and TX->RX round-trip (requires safer247-rf-gateway-dev running)
.\backend\.venv\Scripts\python.exe rf-gateway\tests\integration\verify_roundtrip.py --base-url http://127.0.0.1:8100
```

### Frontend (`frontend/`)
Run from `C:\Projects\capstone2026\safer247\itsd85\frontend`:

```powershell
# Lint frontend code
npm run lint

# Build production bundle
npm run build
```

---

## Open-Source Libraries & License Credits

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
| **React** | MIT | Frontend UI library |
| **Vite** | MIT | Frontend dev server & bundler |
| **Tailwind CSS** | MIT | Utility-first CSS framework |
| **ESLint** | MIT | JavaScript/React linter |

---

*(Additional sections — Live URL, `docker compose` stack, CI/CD, and Backup/Restore — will be added as Phases 4–6 are completed.)*
