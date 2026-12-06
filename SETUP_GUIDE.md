# SAFER 247 — Localhost & Domain Setup Guide

This guide walks through running the full **SAFER 247 Command Center** stack on **localhost** (best for low-latency live acoustic RF decoding) and on a **public HTTPS domain** via Cloudflare Tunnel, plus how to show **both working together** during your defense.

> **Architecture reminder (`compose.yaml`):**
> `proxy` (Caddy) listens on host port **`8080`** (`http://localhost:8080`) and routes `/api/*` → `api` (FastAPI) and `/` → `web` (Nginx + React SPA). `api` talks internally to `db` (PostgreSQL 17 + PostGIS) and `rf-gateway` (Direwolf). `tunnel` (`cloudflared`) forwards your public `https://<your-domain>` straight to `http://proxy:80` inside the same Docker network.

---

## Part 1 — Localhost Setup (Windows Laptop / Fast Acoustic RF Demo)

### Prerequisites
- **Docker Desktop** installed and running.
- Browser: **Chrome** or **Edge** (browsers treat `http://localhost:8080` as a secure context, so microphone capture works without HTTPS).

### Option 1A — Full Docker Compose Stack on `http://localhost:8080` (Recommended)

Runs the exact same production containers (`db`, `rf-gateway`, `api`, `web`, `proxy`) locally without needing a Cloudflare Tunnel token.

#### Step 1: Create `.env` from the template
Open PowerShell in `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
Copy-Item .env.example .env
```

Edit `.env` and fill in local values (never commit `.env`):

```env
APP_ENV=development
APP_VERSION=local
APP_ALLOWED_ORIGINS=http://localhost:8080,http://localhost:5173

POSTGRES_USER=safer247
POSTGRES_PASSWORD=safer247_local_dev_password
POSTGRES_DB=safer247
DATABASE_URL=postgresql+psycopg://safer247:safer247_local_dev_password@db:5432/safer247

JWT_SECRET_KEY=replace-with-a-random-string-at-least-32-characters-long
JWT_ACCESS_TOKEN_EXPIRE_MINUTES=60
JWT_REFRESH_TOKEN_EXPIRE_DAYS=7
LOGIN_RATE_LIMIT_MAX_ATTEMPTS=5
LOGIN_RATE_LIMIT_WINDOW_SECONDS=60

SEED_ADMIN_USERNAME=admin
SEED_ADMIN_PASSWORD=AdminDevPassword2026!
SEED_DISPATCHER_USERNAME=dispatcher
SEED_DISPATCHER_PASSWORD=DispatcherDevPassword2026!

RF_GATEWAY_URL=http://rf-gateway:8100
RF_DEFAULT_TXDELAY_MS=600
HQ_LATITUDE=7.9186
HQ_LONGITUDE=125.3286

TUNNEL_TOKEN=unused-for-localhost-only
```

#### Step 2: Build and start the 5 local services (without `tunnel`)
Run from `C:\Projects\capstone2026\safer247\itsd85`:

```powershell
docker compose -p safer247 up -d --build db rf-gateway api web proxy
```

> Starting the 5 named services leaves `tunnel` stopped so it will not restart-loop on a dummy `TUNNEL_TOKEN`.

#### Step 3: Run database migrations and seed PostGIS data
```powershell
docker compose -p safer247 exec api alembic upgrade head
docker compose -p safer247 exec api python -m app.db.seed
```

- `alembic upgrade head` creates all 11 PostgreSQL + PostGIS tables and spatial indexes.
- `python -m app.db.seed` is idempotent and loads the **24 official San Fernando, Bukidnon barangay polygons**, 5 system incident types, demo accounts (`admin` / `dispatcher`), sample responders, templates, and incidents.

#### Step 4: Verify localhost is healthy
```powershell
docker compose -p safer247 ps
curl.exe -s http://localhost:8080/api/health
```

Expected health JSON:
```json
{"status":"ok","version":"local","database":"ok","rf_gateway":"ok"}
```

Open in your browser:
- **Command Center UI:** `http://localhost:8080`
- **Swagger / OpenAPI Docs:** `http://localhost:8080/api/docs`

Log in with your `SEED_ADMIN_USERNAME` / `SEED_ADMIN_PASSWORD`, click the **Mic** toggle in the top header bar to start the Always-On Acoustic Mic Bridge, and allow microphone permission.

---

### Option 1B — Hot-Reload Dev Mode (`http://localhost:5173`)
If you are actively editing code and want live reload (Vite `:5173` + Uvicorn `:8000` + standalone Postgres `:5433` + `rf-gateway` `:8100`), follow the dev commands in [README.md](./README.md).
*(Note: Stop the `docker compose` stack first if port `8080` or `8100` conflicts, and remember `DATABASE_URL` in dev mode points to `127.0.0.1:5433` and `RF_GATEWAY_URL` points to `http://127.0.0.1:8100`.)*

---

## Part 2 — Domain Setup (Ubuntu VM + Cloudflare Tunnel HTTPS)

This deploys all **6 containers** (`db`, `rf-gateway`, `api`, `web`, `proxy`, `tunnel`) behind HTTPS on your custom domain without opening inbound ports on your VM firewall.

### Prerequisites
- **Ubuntu VM** with Docker Engine and Docker Compose plugin (`docker compose version`) installed.
- A domain managed in **Cloudflare DNS** and a **Cloudflare Zero Trust** account (free tier works).

### Step 1: Create the Cloudflare Tunnel & Public Hostname
1. Go to **Cloudflare Zero Trust Dashboard → Networks → Tunnels → Create a tunnel**.
2. Choose **Cloudflared**, give it a name (e.g., `safer247-prod`), and copy the **Tunnel Token** (the long string after `--token`).
3. Under **Public Hostname**, click **Add a public hostname**:
   - **Subdomain / Domain:** e.g., `safer247.yourdomain.com`
   - **Service Type:** `HTTP`
   - **URL:** `proxy:80`
     *(Important: use `proxy:80`, not `localhost:8080`, because `tunnel` runs inside the same Docker Compose network as the `proxy` Caddy container.)*
4. Save the hostname. Cloudflare automatically creates the CNAME record and provisions HTTPS.

### Step 2: Create the production `.env` file on the Ubuntu VM
On the Ubuntu VM, create the secrets file outside the git repo (this matches `.github/workflows/ci-cd.yml`):

```bash
mkdir -p "$HOME/secrets"
chmod 700 "$HOME/secrets"
nano "$HOME/secrets/finalproject.env"
```

Paste and customize with **real, strong secrets** and your actual domain:

```env
APP_ENV=production
APP_VERSION=v1.0
APP_ALLOWED_ORIGINS=https://safer247.yourdomain.com,http://localhost:8080

POSTGRES_USER=safer247
POSTGRES_PASSWORD=GENERATE_A_STRONG_DB_PASSWORD
POSTGRES_DB=safer247
DATABASE_URL=postgresql+psycopg://safer247:GENERATE_A_STRONG_DB_PASSWORD@db:5432/safer247

JWT_SECRET_KEY=GENERATE_A_64_CHAR_RANDOM_SECRET
JWT_ACCESS_TOKEN_EXPIRE_MINUTES=60
JWT_REFRESH_TOKEN_EXPIRE_DAYS=7
LOGIN_RATE_LIMIT_MAX_ATTEMPTS=5
LOGIN_RATE_LIMIT_WINDOW_SECONDS=60

SEED_ADMIN_USERNAME=admin
SEED_ADMIN_PASSWORD=GENERATE_A_STRONG_ADMIN_PASSWORD
SEED_DISPATCHER_USERNAME=dispatcher
SEED_DISPATCHER_PASSWORD=GENERATE_A_STRONG_DISPATCHER_PASSWORD

RF_GATEWAY_URL=http://rf-gateway:8100
RF_DEFAULT_TXDELAY_MS=600
HQ_LATITUDE=7.9186
HQ_LONGITUDE=125.3286

TUNNEL_TOKEN=PASTE_YOUR_CLOUDFLARE_TUNNEL_TOKEN_HERE
```

Lock down file permissions and generate random secrets if needed:

```bash
chmod 600 "$HOME/secrets/finalproject.env"
# Helper to generate a strong 64-hex-char secret:
openssl rand -hex 32
```

### Step 3: Clone repo (if deploying manually) & start all 6 containers
From your project directory (`itsd85/`) on the Ubuntu VM:

```bash
cp "$HOME/secrets/finalproject.env" .env
docker compose -p safer247 up -d --build --remove-orphans
```

*(If your self-hosted GitHub Actions runner is configured per `.github/workflows/ci-cd.yml`, pushing to `main` automatically runs these exact deploy, migrate, seed, and health-check steps.)*

### Step 4: Run database migrations and seed data
```bash
docker compose -p safer247 exec -T api alembic upgrade head
docker compose -p safer247 exec -T api python -m app.db.seed
```

### Step 5: Verify both local VM health and public HTTPS domain
On the VM:
```bash
docker compose -p safer247 ps
docker compose -p safer247 logs --tail 30 tunnel
curl -fs http://localhost:8080/api/health
```

From any browser / phone on the internet:
- **Health Check:** `https://safer247.yourdomain.com/api/health` → `{"status":"ok","version":"...","database":"ok","rf_gateway":"ok"}`
- **Command Center UI:** `https://safer247.yourdomain.com` (verify the HTTPS padlock icon)
- **Swagger / OpenAPI Docs:** `https://safer247.yourdomain.com/api/docs`

---

## Part 3 — Demoing on Localhost While Showing the Domain Works

Why the domain decodes slower: the browser mic bridge uploads **48 KB of raw 48 kHz PCM every 500 ms** serially. Through residential internet + Cloudflare Tunnel, round-trips > 500 ms create a rolling queue backlog, whereas localhost round-trips take ~20–50 ms.

Pick the setup that matches where your containers run during defense:

### Setup A (Best) — Laptop runs ALL 6 containers (including `tunnel`)
If you run Docker Compose **on your presentation laptop** with your real `TUNNEL_TOKEN` in `.env` and `APP_ALLOWED_ORIGINS=https://safer247.yourdomain.com,http://localhost:8080`:

```powershell
# On your Windows laptop in C:\Projects\capstone2026\safer247\itsd85
docker compose -p safer247 up -d --build --remove-orphans
docker compose -p safer247 exec api alembic upgrade head
docker compose -p safer247 exec api python -m app.db.seed
```

*(Make sure the `tunnel` container on the Ubuntu VM is stopped first so two tunnels don't compete for the same token: `docker compose -p safer247 stop tunnel` on the VM.)*

Now **both URLs hit the exact same live database**:
1. Open **`http://localhost:8080`** on your main laptop window → turn **Mic Bridge ON** (instant local decoding).
2. Open **`https://safer247.yourdomain.com`** in a second window, second laptop, or a panelist's phone → keep **Mic Bridge OFF**.
3. Transmit an incident/message from the Android app over radio → localhost decodes it in ~1 second, and **the HTTPS domain updates live via SSE** right in front of the panel.

### Setup B — Ubuntu VM hosts the domain, Laptop connects directly over LAN/SSH
If your stack stays running on the **Ubuntu VM** (on the same LAN/hotspot as your laptop):
1. From your Windows laptop, forward port `8080` directly to the VM over local Wi-Fi/LAN (bypassing Cloudflare Tunnel for the heavy 48 kHz PCM stream):
   ```powershell
   ssh -N -L 8080:127.0.0.1:8080 <vm-user>@<vm-lan-ip>
   ```
2. Open **`http://localhost:8080`** on your laptop → turn **Mic Bridge ON** (audio goes directly over local LAN to the VM).
3. Open **`https://safer247.yourdomain.com`** on another tab or phone → keep **Mic Bridge OFF** (watches the exact same VM database update live over HTTPS!).

### Setup C — Two Independent Stacks (Laptop Localhost + Separate Remote VM Domain)
If the Ubuntu VM is remote (not on your LAN) and you run a separate local Docker stack on your laptop:
1. **First (Domain proof — 1 min):** Open `https://safer247.yourdomain.com` to show production HTTPS deployment, `/api/health`, `/api/docs`, login, map, and test RF decoding via **RF Gateway → WAV Tester** (or 1 live radio packet).
2. **Second (Live acoustic RF demo):** Switch to `http://localhost:8080` for rapid multi-packet Android ↔ radio ↔ Command Center testing. Explain to the panel that streaming uncompressed 48 kHz PCM over local LAN/localhost mirrors real MDRRMO disaster operations where the radio receiver connects directly to the on-site server even when internet is down.

---

## Part 4 — Useful Operational & Troubleshooting Commands

Run from `itsd85/`:

```powershell
# Check status of all containers
docker compose -p safer247 ps

# Follow logs for API, Direwolf RF Gateway, or Cloudflare Tunnel
docker compose -p safer247 logs -f api rf-gateway
docker compose -p safer247 logs -f tunnel

# Demo T3 graceful offline fallback (stop rf-gateway, send a message -> queues safely)
docker compose -p safer247 stop rf-gateway
# Restore rf-gateway
docker compose -p safer247 start rf-gateway

# Stop everything cleanly (keeps PostgreSQL database volume intact)
docker compose -p safer247 down

# Full reset (DELETES local database data; re-run alembic + seed afterward)
docker compose -p safer247 down -v
```

### Quick Checklist Before Defense
- Keep **Mic Bridge ON in only one browser tab** (turn it OFF on any viewer/domain tab so audio is not ingested twice).
- Confirm `/api/health` returns `"database": "ok"` and `"rf_gateway": "ok"` on both `http://localhost:8080/api/health` and `https://<your-domain>/api/health`.
- Make sure `APP_ALLOWED_ORIGINS` in `.env` includes **both** `http://localhost:8080` and `https://<your-domain>` (no trailing slashes).
- If you update `.env`, recreate `api` and `tunnel` so the new environment variables take effect:
  ```powershell
  docker compose -p safer247 up -d api tunnel
  ```
