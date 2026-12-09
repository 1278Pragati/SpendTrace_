# 🔍 SpendTrace — Automated Financial Intelligence & Bank Statement Ingestion Engine

**SpendTrace** is an enterprise-grade financial analytics backend designed to solve the problem of unorganized, noisy transaction data in personal finance management. Built with **Spring Boot 4**, **Java 25**, **Spring Data JPA**, and **PostgreSQL**, SpendTrace ingests raw bank statements (CSV/PDF), normalizes cryptic merchant strings via regex and fuzzy rule pipelines, categorizes spending, and delivers low-latency aggregation APIs.

---

## 📐 End-to-End System Architecture
┌──────────────────────────────────┐
│     User Client / Postman        │
└────────────────┬─────────────────┘
│ (Multipart/REST)
▼
┌──────────────────────────────────┐
│   Spring Security Filter Chain   │
│    (Stateless JWT Validation)    │
└────────────────┬─────────────────┘
│
▼
┌──────────────────────────────────┐
│    Statement Ingestion Engine    │
│       (CSV & PDF Parser)         │
└────────────────┬─────────────────┘
│
▼
┌──────────────────────────────────┐
│   Merchant Normalization Pipeline│
│   (Tokenization & Pattern Rules) │
└────────────────┬─────────────────┘
│
▼
┌──────────────────────────────────┐
│   Spring Data JPA / Persistence  │
│     (Transactional Batch Save)   │
└────────────────┬─────────────────┘
│
▼
┌──────────────────────────────────┐
│   PostgreSQL Relational DB       │
│  (Indexed Views & Aggregations)  │
└──────────────────────────────────┘

---

## 🌟 Key Features & Core Capabilities

* **Multi-Format Ingestion Engine:** Robust streaming parsers for standard bank exports (CSV/PDF) supporting arbitrary schemas and multi-column headers.
* **Smart Merchant Normalization:** Automatically strips terminal IDs, dates, location codes, and transaction hashes (e.g., transforms `POS TXN 08/08 AMZN*MKTP US #9842` into clean `Amazon`).
* **Categorization Engine:** Pattern-matching algorithms that automatically assign spending into categories like *Utilities*, *Dining*, *Subscriptions*, and *Transfers*.
* **Recurring Subscription Detection:** Aggregates transaction intervals and amounts to flag passive recurring charges.
* **Role-Based Access Control (RBAC):** Complete isolation of user workspace data using Spring Security JWT tokens and method-level access authorization.
* **High-Performance Aggregations:** Database-level summary queries optimized with indexing for instant monthly budget and category analytics.

---

## 🗄️ Database ERD / Schema Design

┌─────────────────┐       1 : N       ┌───────────────────┐
│      USERS      ├───────────────────►   TRANSACTIONS    │
├─────────────────┤                   ├───────────────────┤
│ id (UUID, PK)   │                   │ id (UUID, PK)     │
│ email (UNIQUE)  │                   │ user_id (FK)      │
│ password_hash   │                   │ raw_description   │
│ created_at      │                   │ clean_merchant    │
└────────┬────────┘                   │ amount (DECIMAL)  │
│                            │ category          │
│ 1 : N                      │ transaction_date  │
▼                            │ statement_id (FK) │
┌─────────────────┐                   └───────────────────┘
│   STATEMENTS    │                             ▲
├─────────────────┤                             │
│ id (UUID, PK)   │                             │
│ user_id (FK)    │ ────────────────────────────┘ 1 : N
│ file_name       │
│ upload_date     │
└─────────────────┘


---

## 🛠️ Technical Stack & Dependencies

| Component | Technology | Purpose |
| :--- | :--- | :--- |
| **Language** | Java 25 | Latest features & performance improvements |
| **Framework** | Spring Boot 4.0.7 | Core backend ecosystem |
| **Security** | Spring Security 7.x + JWT | Stateless authentication & authorization |
| **Database** | PostgreSQL 18+ | Primary relational database |
| **ORM** | Spring Data JPA / Hibernate 7 | Persistence abstraction and entity mapping |
| **Parsers** | Apache PDFBox / OpenCSV | High-speed document streaming and parsing |
| **Boilerplate** | Project Lombok | Auto-generated getters, setters, builders, logging |

---

## 🚀 REST API Reference Architecture

### 1. Authentication Endpoints
* `POST /api/v1/auth/register` — Register a new user account.
* `POST /api/v1/auth/login` — Authenticate credentials and receive a JWT Bearer Token.

### 2. Statement & Ingestion
* `POST /api/v1/statements/upload` — Upload a `.csv` or `.pdf` bank statement file (`multipart/form-data`).
* `GET /api/v1/statements` — List metadata of all uploaded statements for the authenticated user.

### 3. Transactions & Analytics
* `GET /api/v1/transactions` — Query paginated transactions with filter parameters (category, merchant, date range).
* `GET /api/v1/analytics/summary` — Returns total spend, total income, and net balance for a given month/year.
* `GET /api/v1/analytics/categories` — Breakdown of spending percentages per category.
* `GET /api/v1/analytics/subscriptions` — Returns list of identified recurring subscription transactions.

---

## ⚙️ Local Development Setup

### Prerequisites
* **JDK 21 or 25** installed (`java -version`)
* **PostgreSQL** running locally on port `5432`
* **Maven 3.8+** (or use the included `./mvnw` wrapper)

### 1. Database Initialization
Log into PostgreSQL and create the target database:
```sql
CREATE DATABASE spendtrace;
2. Configure Environment Properties
Update src/main/resources/application.properties (or application.yml):

Properties
spring.application.name=spendtrace
spring.datasource.url=jdbc:postgresql://localhost:5432/spendtrace
spring.datasource.username=postgres
spring.datasource.password=YOUR_LOCAL_PASSWORD
spring.datasource.driver-class-name=org.postgresql.Driver

spring.jpa.hibernate.ddl-auto=update
spring.jpa.show-sql=true
spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect

server.port=8080