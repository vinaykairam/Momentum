# Momentum

A personal operating system for daily focus — not a task manager. Organize life into **streams**, queue **items**, and see what to do **today**.

## Stack

| Layer | Tech |
|-------|------|
| Frontend | React, TypeScript, Vite, Tailwind CSS, TanStack Query, Zustand, Framer Motion |
| Backend | FastAPI, SQLAlchemy, SQLite (dev) |
| Data | `backend/momentum.db` (SQLite, local dev) |

## Project structure

```
Momentum/
├── backend/          # FastAPI API + momentum engine
│   ├── app/
│   │   ├── api/routes/   # streams, items, focus, capture
│   │   ├── models/
│   │   └── services/     # momentum_engine, capture
│   ├── .env.example
│   └── requirements.txt
├── frontend/         # React SPA
│   └── src/
└── docker-compose.yml   # Optional Postgres + Redis (not required for local dev)
```

## Quick start

### 1. Backend

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
uvicorn app.main:app --reload --host 127.0.0.1 --port 8000
```

API: http://127.0.0.1:8000  
Health: http://127.0.0.1:8000/health

### 2. Frontend

```bash
cd frontend
npm install
npm run dev
```

App: http://127.0.0.1:5173

The Vite dev server proxies `/api` and `/health` to the backend on port 8000.

## Configuration

Copy `backend/.env.example` to `backend/.env`.

| Variable | Default | Description |
|----------|---------|-------------|
| `DATABASE_URL` | `sqlite:///./momentum.db` | SQLite database path (relative to `backend/`) |
| `SEED_DEMO_DATA` | `false` | Load sample streams/items on first startup |
| `DEBUG` | `true` | Debug mode |
| `REDIS_URL` | `redis://localhost:6379/0` | Reserved for future background jobs |
| `GEMINI_API_KEY` | _(unset)_ | Google AI key for stream suggestions on capture (optional) |
| `GEMINI_MODEL` | `gemini-3.5-flash` | Gemini model used for stream classification |
| `AUTH_ENABLED` | `true` | Require Google sign-in for every page and API call |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | _(unset)_ | Google OAuth client for sign-in |
| `ALLOWED_EMAILS` | _(empty)_ | Comma-separated Google accounts that may sign in |
| `PUBLIC_URL` | _(unset)_ | Address people use, e.g. `https://momentum.example.com` (optional) |
| `SESSION_DAYS` | `30` | How long a sign-in lasts |

## Sign-in (Google)

Momentum only lets in the Google accounts listed in `ALLOWED_EMAILS`.

1. In [Google Cloud Console](https://console.cloud.google.com/apis/credentials), create an **OAuth client ID** of type **Web application**. (If asked, set up the consent screen as *External* and add yourself as a test user.)
2. Under **Authorized redirect URIs**, add every address you open Momentum on, followed by `/auth/callback`, for example:
   - `http://localhost:8080/auth/callback` (Docker on this machine)
   - `http://localhost:5173/auth/callback` (Vite dev server)
   - `https://momentum.example.com/auth/callback` (your public address)

   Google only accepts `http://` for `localhost`; anything else must be `https://`.
3. In `backend/.env`, set `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, a random `SECRET_KEY` (`openssl rand -hex 32`) and `ALLOWED_EMAILS`.
4. Restart the backend (`docker compose up -d --build`).

**Adding people:** append their Google email to `ALLOWED_EMAILS` (comma-separated) and restart the backend. Removing an email signs that person out on their next request.

Sign out from the icon on the Today page, or open `/auth/logout`.

For local development without Google, set `AUTH_ENABLED=false`.

## Features

- **Today** — daily focus list picked by the momentum engine (weekday / weekend / everyday streams)
- **Capture** (`⌘J`) — AI suggests which stream fits; if unclear, you pick from options, then save
- **All Items** — view queue by stream, move items between streams/sub-streams, delete
- **Streams** — create and manage streams and sub-streams
- **Focus mode** — open an item, add notes, log done

## API overview

All routes are prefixed with `/api`.

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/dashboard` | Today's focus |
| `GET` | `/streams` | List streams |
| `POST` | `/streams` | Create stream |
| `PATCH` | `/streams/{id}` | Update stream |
| `DELETE` | `/streams/{id}` | Delete stream (cascades) |
| `GET` | `/items` | List items |
| `PATCH` | `/items/{id}` | Update item (status, stream, notes, …) |
| `DELETE` | `/items/{id}` | Delete item |
| `POST` | `/capture/suggest-stream` | Suggest stream for new capture (AI or keyword fallback) |
| `POST` | `/capture` | Capture content into a stream |

## Data & reset

Items and streams are stored in `backend/momentum.db`.

To wipe everything and start fresh:

```bash
# Stop the backend first, then:
rm backend/momentum.db
# Restart backend — tables are recreated on startup
```

## Run with Docker

Requires [Docker Desktop](https://www.docker.com/products/docker-desktop/) (or Docker Engine + Compose).

From the project root (`Momentum/`, where `docker-compose.yml` lives):

```bash
cd /path/to/Momentum
docker compose up --build
```

| Service | URL |
|---------|-----|
| **App (UI)** | http://localhost:8080 |
| **API** | http://localhost:8000 (this machine only) |
| **Health** | http://localhost:8000/health |

The UI container proxies `/api` to the backend. Data is stored in a Docker volume (`momentum_data`) so it survives restarts.

**Stop**

```bash
docker compose down
```

**Stop and delete data**

```bash
docker compose down -v
```

**Run in background**

```bash
docker compose up --build -d
docker compose logs -f
```

**Optional Postgres + Redis** (not wired into the app yet):

```bash
docker compose --profile extras up -d postgres redis
```

## Scripts

**Frontend**

```bash
npm run dev      # dev server
npm run build    # production build
npm run preview  # preview production build
```

**Backend**

```bash
uvicorn app.main:app --reload --port 8000
```
