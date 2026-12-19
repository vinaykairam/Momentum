# Momentum

A personal operating system for daily focus — not a task manager. Organize life into **streams**, queue **items**, and see what to do **today**.

## Stack

| Layer | Tech |
|-------|------|
| Frontend | React, TypeScript, Vite, Tailwind CSS, TanStack Query, Zustand, Framer Motion (served by nginx) |
| Backend | Java 21, Spring Boot 3, Spring Data JPA, Flyway |
| Database | PostgreSQL 17 |

Each runs in its own Docker container: `postgres`, `backend`, `frontend`.

## Project structure

```
Momentum/
├── backend/                       # Spring Boot API + momentum engine
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/momentum/
│       │   ├── web/               # controllers: streams, items, focus, capture, nojs, auth
│       │   ├── service/           # momentum engine, Lab, workouts, item coach, capture, Gemini
│       │   ├── model/  repo/      # JPA entities and repositories
│       │   └── config/
│       └── resources/db/migration # Flyway SQL migrations (the schema)
├── frontend/                      # React SPA + nginx config
├── scripts/sqlite_to_postgres.py  # one-time import of the old SQLite database
└── docker-compose.yml
```

## Quick start (Docker)

```bash
cp .env.example .env                  # set POSTGRES_PASSWORD (openssl rand -hex 24) and TZ
cp backend/.env.example backend/.env  # app settings, see Configuration
docker compose up -d --build
```

| Service | URL |
|---------|-----|
| **App (UI)** | http://localhost:8080 |
| **API** | http://localhost:8000 (this machine only) |
| **Health** | http://localhost:8000/health |

The UI container proxies `/api`, `/auth` and `/nojs` to the backend. Postgres is only reachable
from the other containers; its data lives in the `postgres_data` volume. Flyway creates and
upgrades the schema when the backend starts.

```bash
docker compose logs -f backend        # follow logs
docker compose down                   # stop (data kept)
docker compose exec postgres psql -U momentum   # SQL shell
```

**Backup / restore**

```bash
docker compose exec -T postgres pg_dump -U momentum -Fc momentum > momentum.dump
docker compose exec -T postgres pg_restore -U momentum -d momentum --clean --if-exists < momentum.dump
```

## Local development

Backend (needs JDK 21 and Maven, and a Postgres: `docker compose up -d postgres` plus a port mapping, or your own):

```bash
cd backend
DB_URL=jdbc:postgresql://localhost:5432/momentum DB_PASSWORD=... mvn spring-boot:run
mvn test
```

`KEY=value` lines in `backend/.env` are read when running from the `backend/` folder.

Frontend:

```bash
cd frontend
npm install
npm run dev
```

App: http://127.0.0.1:5173. The Vite dev server proxies `/api` and `/health` to the backend on port 8000.

## Configuration

Copy `backend/.env.example` to `backend/.env`. Docker Compose sets the database settings itself.

| Variable | Default | Description |
|----------|---------|-------------|
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/momentum` / `momentum` / `momentum` | Postgres connection (set by Compose) |
| `TZ` | `UTC` | Time zone for "today" and the daily workout (set in `./.env` for Compose) |
| `SEED_DEMO_DATA` | `false` | Load sample streams/items on first startup |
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

Streams and items live in Postgres (Docker volume `postgres_data`). To wipe everything and start fresh:

```bash
docker compose down -v && docker compose up -d --build
```

**Moving from the old SQLite version:** start the stack once (Flyway creates the tables), stop the
backend, import, start it again:

```bash
docker compose up -d --build && docker compose stop backend
python3 scripts/sqlite_to_postgres.py --replace momentum.db \
  | docker compose exec -T postgres psql -U momentum -d momentum -v ON_ERROR_STOP=1
docker compose up -d
```

