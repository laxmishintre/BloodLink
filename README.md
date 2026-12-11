# BloodLink Web – Full-Stack Blood Donor Finder

A complete frontend + backend web application for **BloodLink** with zero external dependencies (runs directly on Java 27's built-in HTTP server and persists donors and sessions to JSON files on disk).

## Features

- **Frontend (`frontend/`)**:
  - Clean, responsive UI in deep red, white, and light pink with automatic dark-mode support
  - **Home**, **Find Donors** (search by blood group and optional city), **Register**, **Log in**, and **Dashboard**
  - Edit profile, toggle donation availability, control contact-sharing consent, and delete account with confirmation
- **Backend (`src/com/bloodlink/web/`)**:
  - Embedded multi-threaded HTTP server (`com.sun.net.httpserver.HttpServer`) serving static assets and REST endpoints
  - PBKDF2-HMAC-SHA256 password hashing with random salts and constant-time comparison
  - `HttpOnly; SameSite=Lax` cookie sessions stored persistently in `data/sessions.json`
  - Persistent donor storage in `data/donors.json` using atomic file writes
  - Server-side input validation and privacy enforcement (unconsented donors' phone/email are never returned in public search responses)

## API Endpoints

- `GET /api/health` – Server health and donor counts
- `GET /api/donors?bloodGroup=...&city=...` – Search available donors
- `POST /api/auth/register` – Register a new donor account
- `POST /api/auth/login` – Log in and set session cookie
- `POST /api/auth/logout` – Log out and clear session cookie
- `GET /api/me` – Get the currently logged-in donor profile
- `PUT /api/me` – Update profile details and contact consent
- `PATCH /api/me/availability` – Toggle or set donor availability
- `DELETE /api/me` – Permanently delete account

## Running the App

From `bloodlink-web`:

```powershell
.\run.ps1
```

Then open **http://127.0.0.1:8080** in your browser. (Set `$env:PORT = "3000"` before running to use another port.)

On first run (when `data/donors.json` does not exist yet), 4 sample donors are seeded so search works immediately. You can also log in with any seeded sample email (e.g. `aarav.sharma@example.org`, password `Donor@123`) or register your own account.

## Running Automated Tests

```powershell
.\test.ps1
```
