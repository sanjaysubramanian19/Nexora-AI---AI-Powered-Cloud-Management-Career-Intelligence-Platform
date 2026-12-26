# Nexora AI — Cloud Management & Career Intelligence Platform

**Nexora AI** *(formerly CloudDeploy)* is a unified full-stack platform combining **Cloud Management** and **Career Intelligence**, built with **React + Vite**, **Spring Boot (Java 17)**, **MySQL 8**, and **Google Gemini Free Tier**.

### Platform Pillars

- **Cloud Management:** Application management, persistent artifact storage, local resource monitoring (JVM/disk/storage/DB health), and the AI-powered Cloud Assistant.
- **Career Intelligence:** AI-powered Resume Analysis, deterministic + AI-explained Job Matching, and AI-powered Interview Preparation.

It is engineered to run completely locally on macOS (or Linux/Windows) via **Docker Compose** with **zero AWS dependencies, zero cloud billing, and no paid services required**.

> **Important Runtime Note:** All core features — authentication, application tracking, recorded deployment history, local file storage (upload/download/delete), local JVM/disk metrics, resume parsing (PDF/DOCX/TXT), and deterministic job-match scoring — run **100% locally and offline** inside Docker. **Google Gemini** is an **external API** that requires an internet connection and a free API key from Google AI Studio; when no key is configured or free-tier quota is exhausted, non-AI features continue to work normally.

---

## Key Features

### Core Local Platform (No Cloud Billing)
- **Authentication & Multi-Tenant Authorization:** Stateless JWT authentication with BCrypt password hashing and role-based access (`USER` and `ADMIN`), isolating every user's applications, deployments, files, resumes, jobs, and AI sessions.
- **Application & Recorded Deployment Management:** Full CRUD for applications plus manual deployment audit history (`SUCCESS`, `RUNNING`, `PENDING`, `FAILED`, `OFFLINE`). Recorded statuses are explicitly labeled as local audit entries rather than live cloud provisioning.
- **Persistent Local File Storage (Replaces AWS S3):** Upload, list, download, and delete application artifacts (up to 10 MB) and resumes on a Docker-persisted volume (`/app/uploads`). Files stay private and are served through **time-limited HMAC-SHA256 signed download links** (`/api/files/{id}/download?expires=...&sig=...`) or authenticated JWT requests, with strict path-traversal and dangerous-extension filtering.
- **Local Application Metrics (Replaces AWS CloudWatch):** Live `/api/metrics` endpoint and Dashboard panel exposing JVM heap memory, disk space, local upload storage usage, MySQL connectivity, uptime, CPU count, and Gemini configuration status.

### Google Gemini Free Tier AI Suite
- **AI Resume Intelligence:** Extracts text from PDF (Apache PDFBox), DOCX (Apache POI), and TXT resumes, scrubs sensitive credentials (`AIza...`, `sk-...`, GitHub tokens, AWS keys, passwords, private keys, SSNs, cards), and generates structured JSON competency profiles.
- **Deterministic Job-Match Scoring + AI Explanations:** Computes reproducible skill-coverage scores across programming, cloud, DevOps, backend, database, and experience categories locally. When Gemini is available, enriches matches with qualitative JSON explanations; when unavailable or rate-limited (`429`), automatically returns the deterministic score and clear status notice.
- **AI Interview Question Generator:** Generates exactly 10 structured technical interview questions across 13 categories and 3 difficulty levels (`BEGINNER`, `INTERMEDIATE`, `ADVANCED`) grounded in analyzed resumes and identified skill gaps.
- **AI Troubleshooting Assistant:** Context-aware multi-turn SRE chat grounded in stored application metadata, recorded deployment logs, and user-pasted snippets (advisory text only — never executes shell commands).

---

## Architecture

```mermaid
flowchart LR
    Browser["Browser (macOS)<br/>http://localhost:3000"] --> Nginx["Frontend Container<br/>React + Vite + Nginx"]
    Nginx -->|"Static SPA"| Browser
    Nginx -->|"/api/* Reverse Proxy"| Backend["Backend Container<br/>Spring Boot 4 / Java 17"]

    Backend --> MySQL["MySQL 8.0 Container<br/>Named Volume: mysql_data"]
    Backend --> Storage["Local File Storage<br/>Named Volume: uploads_data"]
    Backend --> Metrics["LocalMetricsService<br/>JVM / Disk / DB / Uptime"]
    Backend -.->|"Optional HTTPS<br/>(x-goog-api-key header)"| Gemini["Google Gemini API<br/>Free Tier (External Internet)"]
```

### Design Highlights
- **Zero Secrets in Frontend:** `GEMINI_API_KEY` is read exclusively by the Spring Boot backend from environment variables and sent via the `x-goog-api-key` HTTP header (never in URLs, logs, or frontend bundles).
- **Cost Safety by Default:** `AIProviderConfig` defaults exclusively to Google Gemini Free Tier (`gemini-3.5-flash-lite`, configurable via `GEMINI_MODEL`). There is **no automatic fallback** to paid models or other AI providers.
- **Graceful Degradation:** Missing keys return HTTP `503` with setup guidance; free-tier quota exhaustion returns HTTP `429` (`QUOTA_EXCEEDED`) with clear user messaging; timeouts return HTTP `504`.

---

## Technology Stack

| Layer | Technologies |
| :--- | :--- |
| **Frontend** | React 18, Vite 5, React Router 6, Axios, Lucide Icons, Nginx (unprivileged reverse proxy) |
| **Backend** | Java 17, Spring Boot 4.1.1, Spring Security, Spring Data JPA, Hibernate, JWT (`jjwt`) |
| **Document Parsing** | Apache PDFBox 3.0.4 (PDF), Apache POI 5.2.5 (DOCX) |
| **Database** | MySQL 8.0 (persistent Docker volume `mysql_data`), H2 (in-memory automated tests) |
| **File Storage** | Persistent local filesystem (`LocalStorageService`, Docker volume `uploads_data`) + HMAC-SHA256 signed download tokens |
| **AI Integration** | Google Gemini Developer API (`generateContent`, structured JSON via `responseMimeType: "application/json"`) |
| **Observability** | Local JVM/OS/Disk/DB metrics (`/api/metrics`, `/api/health`) |
| **Containers** | Docker & Docker Compose (multi-stage builds, non-root containers, health checks) |

---

## macOS Setup

### Prerequisites
- **Docker Desktop for Mac** (Apple Silicon or Intel): https://www.docker.com/products/docker-desktop/
- **Git** (optional if using the ZIP archive)
- A modern web browser

*(No local Java, Maven, Node.js, or MySQL installation is needed when running via Docker Compose.)*

### Quick Start (Docker Compose)

1. **Clone or unzip the project and enter the folder:**
   ```bash
   cd CloudDeploy-main
   ```

2. **Create your local `.env` file from the template:**
   ```bash
   cp .env.example .env
   ```

3. **Generate a strong `JWT_SECRET` and set local database passwords in `.env`:**
   ```bash
   openssl rand -hex 32
   ```
   Open `.env` in your editor and replace:
   - `DB_PASSWORD` — any strong local password
   - `MYSQL_ROOT_PASSWORD` — a different strong local password
   - `JWT_SECRET` — the 64-character hex string generated above
   - `GEMINI_API_KEY` — *(optional)* paste your free-tier key from Google AI Studio, or leave blank to run offline

4. **Build and start all three services (MySQL, Spring Boot backend, React frontend):**
   ```bash
   docker compose up --build -d
   ```

5. **Open the application:**
   - **Web App:** http://localhost:3000 (configurable via `FRONTEND_PORT` in `.env`)
   - **Health Check:** http://localhost:3000/api/health

> **Note:** On first startup, Docker downloads base images and Maven/npm dependencies, and MySQL initializes its database. Wait ~60–90 seconds for health checks to turn `healthy`.

---

## Useful Docker Compose Commands

```bash
# Start / rebuild containers in background
docker compose up --build -d

# Check container status and health
docker compose ps

# Follow logs (all services or a specific service)
docker compose logs -f
docker compose logs -f backend

# Stop containers (preserves MySQL data and uploaded files)
docker compose down

# Stop containers AND permanently delete all local data volumes
docker compose down -v
```

---

## Google Gemini Free Tier Configuration

### How to Get a Free-Tier API Key (No Billing Required)
1. Sign in to **Google AI Studio**: https://aistudio.google.com/apikey
2. Click **Create API key** (in a new or existing project without a paid billing account linked).
3. Copy the generated key (starts with `AIza...`).
4. Paste it into your local `.env` file:
   ```env
   AI_PROVIDER=gemini
   GEMINI_API_KEY=your_actual_key_here
   GEMINI_MODEL=gemini-3.5-flash-lite
   GEMINI_TIMEOUT_SECONDS=30
   ```
5. Restart the backend container so it picks up the new environment variable:
   ```bash
   docker compose up -d backend
   ```
6. Verify configuration (without exposing the key):
   ```bash
   curl http://localhost:3000/api/health
   ```
   Look for `"aiProvider": "gemini"` and `"aiConfigured": true`.

### Verified Free-Tier Model Choice
- **Default model:** `gemini-3.5-flash-lite`
- **Verification note:** According to Google's official Gemini API deprecation documentation (`ai.google.dev/gemini-api/docs/deprecations`), `gemini-2.5-flash` is deprecated and requests to it are routed to `gemini-3.5-flash-lite`. Per `ai.google.dev/gemini-api/docs/pricing`, `gemini-3.5-flash-lite` offers a free tier with free input/output tokens (no billing account required for eligible free-tier usage).
- You can override the model at any time using `GEMINI_MODEL` in `.env` (check current eligibility in Google AI Studio before switching models).

### Free-Tier Limitations
- **Internet Required:** Gemini requests call `https://generativelanguage.googleapis.com/v1beta/models/{GEMINI_MODEL}:generateContent` over HTTPS. All non-AI features remain usable offline.
- **Rate Limits (RPM / TPM / RPD):** Free-tier usage is subject to per-project requests-per-minute, tokens-per-minute, and requests-per-day limits enforced by Google AI Studio. Daily quotas reset at midnight Pacific Time. Check your project's live limits at https://aistudio.google.com/rate-limit.
- **Quota Exhaustion Handling:** When Google returns HTTP `429` (`RESOURCE_EXHAUSTED`), Nexora AI returns HTTP `429` with a clear message in the UI and **never switches to a paid model**. Job matching continues to return its deterministic score with a quota notice.
- **Data Privacy on Free Tier:** Under Google's Free Tier terms, prompts and responses sent to the Gemini API may be used by Google to improve its products. Do not submit confidential production secrets or sensitive PII (Nexora AI automatically scrubs common credentials before dispatch, as an additional safeguard).

---

## API Endpoints

### Public Endpoints
| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `GET` | `/api/health` | Service health, local storage status, AI provider/configured state, uptime |
| `POST` | `/api/auth/register` | Register a new user account |
| `POST` | `/api/auth/login` | Authenticate and obtain a JWT token |

### Authenticated Core & Metrics Endpoints (`Authorization: Bearer <jwt>`)
| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `GET` | `/api/auth/me` | Current authenticated user profile |
| `GET` | `/api/dashboard` | Application & recorded deployment counts + recent items |
| `GET` | `/api/metrics` | Local JVM memory, disk, storage usage, MySQL status, uptime, AI status |
| `GET` / `POST` | `/api/applications` | List or create applications |
| `GET` / `PUT` / `DELETE` | `/api/applications/{id}` | Retrieve, update, or delete an application |

### Local File Storage Endpoints
| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/applications/{id}/files` | Upload multipart file (max 10 MB) to local volume |
| `GET` | `/api/applications/{id}/files` | List files for an application |
| `GET` | `/api/files/{id}/access-url` | Generate a 15-minute HMAC-signed local download URL |
| `GET` | `/api/files/{id}/download` | Download file (valid signed `expires`+`sig` token **or** JWT owner auth) |
| `DELETE` | `/api/files/{id}` | Delete file from local disk and MySQL metadata |

### Resumes & Jobs Endpoints
| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/resumes/upload` | Upload PDF/DOCX/TXT resume to local storage and extract text |
| `GET` | `/api/resumes` | List uploaded resumes |
| `GET` | `/api/resumes/{id}` | Get resume metadata and extracted text snippet |
| `GET` | `/api/resumes/{id}/download` | Download original resume file (owner/admin JWT) |
| `DELETE` | `/api/resumes/{id}` | Delete resume file and associated analyses |
| `GET` / `POST` | `/api/jobs` | List or create saved job descriptions |
| `GET` / `PUT` / `DELETE` | `/api/jobs/{id}` | Retrieve, update, or delete a job description |

### AI Endpoints (Google Gemini Free Tier)
| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `GET` | `/api/ai/status` | Non-sensitive AI provider/model/configured metadata |
| `POST` | `/api/ai/resume/analyze` | Run structured JSON resume analysis (`503` if no key, `429` if quota exceeded) |
| `GET` | `/api/ai/resume/{id}/analysis` | Retrieve saved resume analysis |
| `POST` | `/api/ai/job-match` | Run deterministic skill match + optional Gemini explanation (fallback on `503`/`429`) |
| `GET` | `/api/ai/job-match` | List saved job matches |
| `GET` | `/api/ai/job-match/{id}` | Retrieve a job match breakdown |
| `GET` | `/api/ai/job-match/resume/{resumeId}` | List job matches for a specific resume |
| `POST` | `/api/ai/interview/generate` | Generate 10 structured technical interview questions |
| `GET` | `/api/ai/interview` / `/api/ai/interview/{id}` | List or retrieve interview sessions |
| `DELETE` | `/api/ai/interview/{id}` | Delete an interview session |
| `POST` | `/api/ai/assistant/chat` | Send a troubleshooting prompt with optional app/deployment/log context |
| `GET` | `/api/ai/assistant/sessions` / `/{id}` | List or retrieve troubleshooting threads |
| `DELETE` | `/api/ai/assistant/sessions/{id}` | Delete a troubleshooting thread |

---

## Testing Instructions

Automated backend tests use an in-memory **H2** database, temporary local filesystem directories, and mocked AI responses (`HttpServer` + Mockito), so they run with **no MySQL instance, no AWS account, and no live Gemini API key**.

### Run Backend Tests Locally (with Java 17+ & Maven)
```bash
cd backend
./mvnw test
```

### Run Backend Tests Inside Docker (No Local Java Needed)
```bash
docker run --rm -v "$(pwd)/backend:/app" -w /app maven:3.9-eclipse-temurin-17 mvn test
```

### Run Frontend Production Build Locally (with Node.js 20+)
```bash
cd frontend
npm ci
npm run build
```

### Run Frontend Production Build Inside Docker (No Local Node Needed)
```bash
docker run --rm -v "$(pwd)/frontend:/app" -w /app node:20-alpine sh -c "npm ci && npm run build"
```

### Key New Test Suites Added
- `backend/src/test/java/com/clouddeploy/service/storage/LocalStorageServiceTest.java` — upload/download/delete lifecycle, empty-dir cleanup, path traversal rejection, HMAC token verification/expiry/tampering, storage usage metrics.
- `backend/src/test/java/com/clouddeploy/service/ai/GeminiAIProviderTest.java` — embedded `HttpServer` tests covering `x-goog-api-key` header auth (no key in URL), structured JSON request/response parsing, thinking-part filtering, unconfigured key (`AIConfigurationException`), quota exhaustion (`429`), invalid key (`403` without secret leak), bad model (`404`), service unavailable (`503`), timeouts (`504`), empty candidates, and Gemini API key redaction.
- `backend/src/test/java/com/clouddeploy/controller/LocalFeaturesIntegrationTest.java` — full Spring Boot MockMvc integration tests for `/api/health`, `/api/metrics`, `/api/ai/status`, real local file upload/signed download/tamper rejection/delete, offline workflows without a Gemini key, and `429` quota-exhaustion handling across AI endpoints.

---

## Screenshots

*(Add screenshots after running `docker compose up --build -d` on your MacBook.)*

| Screen | Placeholder |
| :--- | :--- |
| **Dashboard & Local Metrics** | `![Dashboard Screenshot](docs/screenshots/dashboard.png)` |
| **Application Details & Local File Storage** | `![Application Files Screenshot](docs/screenshots/application-files.png)` |
| **AI Resume Intelligence (Gemini Free Tier)** | `![Resume AI Screenshot](docs/screenshots/resume-ai.png)` |
| **Job Match & Deterministic Breakdown** | `![Job Match Screenshot](docs/screenshots/job-match.png)` |
| **AI Interview Prep** | `![Interview Prep Screenshot](docs/screenshots/interview-prep.png)` |
| **AI Troubleshooting Assistant** | `![Troubleshooting Assistant Screenshot](docs/screenshots/troubleshooting.png)` |

---

## Known Limitations

- **Recorded Deployments Only:** Recording a deployment persists an audit record in MySQL — it does not build, deploy, or monitor live Docker containers or remote servers.
- **External AI Dependency:** Core workflows run locally offline, but AI generation features require internet access and a valid `GEMINI_API_KEY`.
- **Single-Node Local Storage:** Files are stored in a local Docker volume (`uploads_data`) suitable for single-machine development/demos, not horizontally scaled multi-node clusters.
- **Free-Tier Quotas & Latency:** Heavy repeated AI requests may hit Google AI Studio's free-tier rate limits (`HTTP 429`).
- **Database Column Naming:** Entity fields/columns named `s3_key` are intentionally preserved for backward compatibility with existing database schemas and integration tests, even though they now store local relative file keys.
- **Legacy Cloud Artifacts:** The original `infra/` and AWS-focused `docs/` files from the upstream repo remain archived for reference and are not used when running locally with Docker Compose.

---

## Future Improvements

- Add **Testcontainers (MySQL)** integration tests alongside H2 unit/MockMvc tests.
- Add **Spring Boot Actuator / Prometheus** metrics export and historical time-series charts on the Dashboard.
- Add **client-side response caching** and request rate limiting to conserve Gemini free-tier daily quota.
- Support optional **local Ollama** provider adapter for 100% offline LLM inference without internet access.
- Add **automated screenshot capture & GitHub Actions CI** running Maven tests, frontend build, and Docker image verification.
- Add **Flyway database migrations** to formally rename legacy `s3_key` columns to `storage_key`.

---

## License

Built for learning, local demonstration, and SDE internship portfolio showcase.
