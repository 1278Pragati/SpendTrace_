# SpendTrace

[![CI](https://github.com/1278Pragati/SpendTrace_/actions/workflows/ci.yml/badge.svg)](https://github.com/1278Pragati/SpendTrace_/actions/workflows/ci.yml)

**SpendTrace** is a full-stack personal finance analytics app that ingests bank statements (CSV and text or scanned PDFs), scrubs sensitive identifiers, normalizes merchant names with regex/substring rules, computes spending analytics in memory, and provides RAG-backed AI narratives and Q&A.

> First load on Render free tier may take 30 to 60 seconds.

---

## Screenshots

*(Place image files in `docs/screenshots/` to display them here.)*

| Dashboard | Statement Upload |
| :---: | :---: |
| ![Dashboard](docs/screenshots/dashboard.png) | ![Statement Upload](docs/screenshots/upload.png) |

| AI Chat | Quick Triage |
| :---: | :---: |
| ![AI Chat](docs/screenshots/ai-chat.png) | ![Quick Triage](docs/screenshots/quick-triage.png) |

---

## Try the Demo

When started with `DEMO_MODE=true`, `DemoDataRunner` creates a demo user and preloads `interview_demo_statement.csv` (bundled at `src/main/resources/demo/interview_demo_statement.csv`) if the demo account has no statements yet:

* **Email:** `demo@spendtrace.app`
* **Password:** `SpendTraceDemo2026!`

**Demo flow:**
1. Open the login page and click **Fill credentials** in the "Try demo" hint (or type the credentials above).
2. Review the preloaded dashboard (overview KPIs, categories, merchants, time analysis, SpendDNA profile, detected subscriptions, and history timeline).
3. Try **Quick Triage** to categorize unmapped merchants, upload another CSV/PDF statement, or ask questions in **AI Chat** (works offline via deterministic local templates when no AI API key is configured).

---

## System Architecture

```mermaid
flowchart TB
    User["User Browser"] --> Angular["Angular 21 SPA\n(Charts, Upload, Quick Triage, AI Chat)"]
    Angular -->|REST + JWT Bearer| Security["Spring Security Filter Chain\n(Stateless JWT, per-user scoping)"]
    Security --> Controllers["Spring Boot 3.3.4 REST API\n(22 Endpoints)"]

    Controllers --> Ingestion["Statement Ingestion\n(CsvParserService / PdfParserService)"]
    Ingestion --> OCR["Tesseract OCR Fallback\n(for scanned PDFs)"]
    Ingestion --> Privacy["PrivacySanitizerService\n(PII scrubbing & SHA-256 hashing)"]
    Privacy --> Norm["Merchant Normalization\n(LocalRuleEngineService regex/substring\n+ DB rules + AI fallback)"]

    Controllers --> Analytics["SpendTraceAnalyticsEngine\n(In-memory Java aggregation)"]
    Controllers --> AI["SpendTraceAiAssistantService\n(Spring AI 1.0.0-M1 + Gemini compat\n+ local fallback)"]
    AI --> RAG["FinancialRagService\n(Metadata-filtered pgvector RAG)"]

    Retention["HistoryRetentionService\n(Nightly @Scheduled rollup job\narchives >180-day rows)"] --> DB

    Norm --> DB[("PostgreSQL + pgvector\n(6 tables + HNSW cosine index)")]
    Analytics --> DB
    RAG --> DB
```

---

## What It Actually Does

* **Authentication & Data Scoping:** Stateless HS256 JWT authentication (`JJWT 0.12.5`) with BCrypt password hashing. Every API query scopes data to the authenticated user's `userId` extracted from the JWT (no roles or RBAC hierarchy).
* **Statement Ingestion:**
  * **CSV (`OpenCSV 5.9`):** Reads rows into memory, detects common bank header variations (including preamble rows and separate debit/credit or single amount + Dr/Cr columns).
  * **PDF (`Apache PDFBox 3.0.3`):** Extracts embedded text and supports password-protected PDFs. Falls back to **Tesseract OCR** (`eng`) for scanned/image-only PDFs (up to 15 pages at 250 DPI).
* **Privacy & Deduplication:** `PrivacySanitizerService` scrubs UPI IDs, emails, IFSC codes, PAN numbers, phone numbers, account/card references, and long digit sequences before storage. File-level SHA-256 hashes block exact re-uploads; per-row fingerprints skip overlapping transactions across exports.
* **Merchant Normalization & Categorization:**
  1. Static in-memory regex/substring rules (`LocalRuleEngineService`).
  2. Persisted `merchant_rules` lookup (user-taught rules scoped by `user_id`, falling back to shared system/AI rules where `user_id IS NULL`).
  3. Optional Spring AI categorization fallback (`SpringAiCategorizationService`).
  * Unmapped `OTHER` transactions can be batch-tagged via Quick Triage.
* **In-Memory Analytics:** `SpendTraceAnalyticsEngine` and `AnalyticsService` load the user's scoped transactions from PostgreSQL and aggregate overview metrics, category shares, merchant concentration, weekday/weekend breakdowns, SpendDNA behavioral indices, and recurring subscription gaps in Java.
* **AI Money Story & Chat (RAG):** `FinancialRagService` stores statement profiles, transaction chunks, monthly rollups, and cumulative baselines in `rag_documents` with PostgreSQL `pgvector` embeddings (HNSW cosine index) when an API key is configured, and falls back to keyword/metadata ranking when disabled. `AiClientConfig` rewrites Gemini's OpenAI-compatible path (`/openai/v1/` → `/openai/`), fails over on HTTP `429`/`503` across Gemini Flash models, and fills missing `usage` fields.
* **Retention Job:** `HistoryRetentionService` runs nightly at `03:00` (`@Scheduled(cron = "0 0 3 * * ?")`) to roll up transactions older than 180 days into `monthly_behavioral_summaries` and delete aged granular rows.

---

## Tech Stack

| Component | Technology | Version / Notes |
| :--- | :--- | :--- |
| **Language** | Java | 21 |
| **Backend Framework** | Spring Boot | 3.3.4 (Web, Data JPA, Security, Validation) |
| **AI Integration** | Spring AI | 1.0.0-M1 (`spring-ai-openai-spring-boot-starter`, OpenAI/Gemini compatible) |
| **Frontend** | Angular | 21 (`@angular/core ^21.2.0`, Tailwind CSS 4, Chart.js / `ng2-charts`) |
| **Database** | PostgreSQL + pgvector | Relational tables + `vector` column with HNSW index |
| **OCR** | Tesseract OCR | CLI subprocess (`tesseract-ocr`, `tesseract-ocr-eng`) for scanned PDFs |
| **Parsers** | Apache PDFBox / OpenCSV | PDFBox 3.0.3, OpenCSV 5.9 |
| **Auth** | JJWT + BCrypt | JJWT 0.12.5, Spring Security stateless JWT filter |
| **Build & Container** | Maven / Docker | Multi-stage `Dockerfile` (Node 22 → Maven/Temurin 21 → JRE 21 + Tesseract) |

---

## Database Schema (ERD)

All 6 tables use `BIGINT` (`IDENTITY` / `Long`) primary keys:

```mermaid
erDiagram
    users ||--o{ statements : uploads
    users ||--o{ transactions : owns
    users ||--o{ monthly_behavioral_summaries : summarizes
    users ||--o{ rag_documents : indexes
    users ||--o{ merchant_rules : teaches
    statements ||--o{ transactions : contains

    users {
        bigint id PK
        varchar full_name
        varchar email UK
        varchar password
        timestamp created_at
    }

    statements {
        bigint id PK
        bigint user_id FK
        varchar file_name
        varchar file_type
        varchar file_hash
        timestamp uploaded_at
    }

    transactions {
        bigint id PK
        bigint user_id FK
        bigint statement_id FK
        timestamp transaction_date
        varchar raw_description
        varchar clean_merchant
        numeric amount
        varchar type
        varchar category
        varchar fingerprint
    }

    merchant_rules {
        bigint id PK
        bigint user_id FK
        varchar raw_pattern
        varchar clean_merchant
        varchar category
        boolean is_ai_generated
    }

    monthly_behavioral_summaries {
        bigint id PK
        bigint user_id FK
        int summary_year
        int summary_month
        bigint transaction_count
        numeric total_income
        numeric total_spending
        numeric net_cash_flow
        double savings_rate
        numeric weekend_spending
        numeric essential_spending
        numeric discretionary_spending
        numeric micro_spend_total
        varchar persona_archetype
        varchar top_category
        text category_totals_json
        text top_merchants_json
        boolean granular_archived
        timestamp archived_at
        timestamp updated_at
    }

    rag_documents {
        bigint id PK
        bigint user_id FK
        bigint statement_id
        varchar doc_type
        varchar period_key
        varchar title
        text content
        text keywords
        vector embedding
        timestamp updated_at
    }
```

---

## REST API Reference (23 Endpoints)

All endpoints except `/api/v1/health` and `/api/v1/auth/**` require `Authorization: Bearer <token>`.

### Health (1)
* `GET /api/v1/health` — Returns `{ "status": "ok" }`.

### Auth (3)
* `GET /api/v1/auth/config` — Returns runtime auth configuration (`googleClientId`, `demoModeEnabled`).
* `POST /api/v1/auth/google` — Verify a Google Identity Services `idToken` server-side, create/link the user, and return a SpendTrace JWT.
* `POST /api/v1/auth/demo` — Issue a JWT for `demo@spendtrace.app` when `DEMO_MODE=true` (returns `403` otherwise).

### Statements (3)
* `GET /api/v1/statements` — List uploaded statements for the authenticated user with summary totals.
* `POST /api/v1/statements/upload` — Upload a `.csv` or `.pdf` file (`multipart/form-data`, optional `password` param for encrypted PDFs).
* `DELETE /api/v1/statements/{id}` — Delete a statement and its transactions, refresh monthly summaries, and invalidate RAG docs.

### Transactions (4)
* `GET /api/v1/transactions` — Paginated ledger query (`startDate`, `endDate`, `statementId`, `category`, `search`, `Pageable`).
* `GET /api/v1/transactions/unmapped` — Group `OTHER`-category transactions for Quick Triage.
* `POST /api/v1/transactions/quick-triage` — Batch-assign a merchant name and category to matching `OTHER` transactions and save a rule.
* `PATCH /api/v1/transactions/{id}/category` — Update a single transaction's category and learn the rule.

### Analytics (10)
* `GET /api/v1/analytics/overview` — Income, spending, net cashflow, savings rate, daily average, 30-day projection, and largest transaction.
* `GET /api/v1/analytics/categories` — Category totals, shares, counts, and period-over-period deltas.
* `GET /api/v1/analytics/merchants` — Top merchants by spend (`limit`, default `10`) and category concentration share.
* `GET /api/v1/analytics/time-analysis` — Weekday vs. weekend split, day-of-week totals, and optional time-of-day buckets.
* `GET /api/v1/analytics/profile` — SpendDNA behavioral indices, archetype, traits, and insight cards.
* `GET /api/v1/analytics/subscriptions` — Detected monthly/yearly recurring charges.
* `GET /api/v1/analytics/category-breakdown` — Overall debit spending totals and percentage shares per category.
* `GET /api/v1/analytics/monthly-cashflow` — Income, expense, and net savings for a given `month` and `year`.
* `GET /api/v1/analytics/history-timeline` — Active months plus archived monthly behavioral summaries.
* `POST /api/v1/analytics/retention/archive` — Manually archive transactions older than `retentionDays` (default `180`).

### AI Assistant (2)
* `GET /api/v1/ai/story` — Generate "Your Money Story" narrative (accepts `startDate`, `endDate`, `statementId`, `includeHistory`).
* `POST /api/v1/ai/chat` — Ask a question grounded in RAG context (`question` in JSON body; accepts `startDate`, `endDate`, `statementId`, `includeHistory`).

*(SPA routes `/login` and `/dashboard` forward to `index.html`; `/register` redirects to `/login`.)*

---

## Local Development Setup

### Prerequisites
* **Java 21** (e.g. Eclipse Temurin 21)
* **Node.js 22** and npm (for building/running the Angular frontend)
* **PostgreSQL** with the **`pgvector`** extension installed
* **Tesseract OCR** (`tesseract-ocr` and `eng` language data) for scanned PDF support
  * macOS: `brew install tesseract`
  * Ubuntu/Debian: `sudo apt-get install -y tesseract-ocr tesseract-ocr-eng`

### 1. Create the Database & Enable `pgvector`
```sql
CREATE DATABASE spendtrace;
\c spendtrace
CREATE EXTENSION IF NOT EXISTS vector;
```

### 2. Configure `.env` Variables
`src/main/resources/application.yml` imports an optional `.env` file (`spring.config.import: optional:file:.env[.properties]`). Copy `.env.example` to `.env` and populate these variable names:

* `SPRING_DATASOURCE_URL` — JDBC URL for PostgreSQL
* `SPRING_DATASOURCE_USERNAME` — Database username
* `SPRING_DATASOURCE_PASSWORD` — Database password
* `JWT_SECRET` — Required HS256 signing key (at least 32 bytes)
* `OPENAI_API_KEY` — Optional API key (leave `disabled` for offline mode)
* `AI_BASE_URL` — AI endpoint base URL (OpenAI or Gemini OpenAI-compatible URL)
* `AI_MODEL` — Chat model identifier
* `AI_EMBEDDING_MODEL` — Embedding model identifier
* `AI_EMBEDDING_DIMENSIONS` — Embedding vector size matching the `rag_documents.embedding` column
* `CORS_ALLOWED_ORIGINS` — Comma-separated allowed frontend origins
* `DEMO_MODE` — Optional; set to `true` to seed `demo@spendtrace.app` on startup
* `DB_POOL_SIZE` — Optional HikariCP pool size (defaults to `5` in `application.yml`)
* `PORT` — Optional HTTP port (defaults to `8080` in `application.yml`)

### 3. Run Locally
Backend:
```bash
./mvnw spring-boot:run
```

Frontend (in a separate terminal):
```bash
cd frontend
npm ci --legacy-peer-deps
npm start
```

Run backend tests:
```bash
mvn test
```

### 4. Build with Docker
The multi-stage `Dockerfile` builds the Angular SPA, packages it into the Spring Boot JAR, and produces a Temurin 21 JRE image with `tesseract-ocr` installed:

```bash
docker build -t spendtrace .
docker run -p 8080:8080 --env-file .env spendtrace
```

### 5. Deploy on Render
`render.yaml` defines a Docker web service on Render's free plan with health check `/api/v1/health`. Connect the repository in Render, provision a PostgreSQL database with `pgvector` enabled, and configure the environment variables listed in `render.yaml` (plus `DEMO_MODE=true` if you want the seeded demo user).

First load on Render free tier may take 30 to 60 seconds.

---

## Known Limitations

* **No refresh tokens or user roles:** JWTs expire after 24 hours with no refresh flow, and there is no RBAC/admin role system.
* **In-memory story cache:** `SpendTraceAiAssistantService` caches generated stories in a `ConcurrentHashMap` capped at 200 entries; it is lost on restart and not shared across instances.
* **Lightweight post-LLM numeric verifier:** `SpendTraceAiAssistantService` checks `₹`/`Rs.`/`INR` amounts against retrieved context and computed figures (±₹1 rounding tolerance) and falls back to deterministic templates on mismatch; percentages, dates, and qualitative claims are not verified.
* **Render free-tier cold starts:** First load on Render free tier may take 30 to 60 seconds.
* **No frontend component tests:** `frontend/src/app/app.spec.ts` only contains the default Angular `App` smoke test; dashboard and auth components do not have unit tests yet.
