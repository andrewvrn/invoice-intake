# Invoice Intake Service – Architecture

## Overview

Finance staff upload supplier invoices: Peppol UBL, CII, Factur-X, PDF or scans. The API stores the original, queues
the extraction and answers 202 at once. A worker detects the format, extracts the data, runs business checks and marks
the invoice `EXTRACTED` or `NEEDS_REVIEW`. Staff follow the status and find invoices later by supplier, number or date.

```mermaid
flowchart LR
  B["Browser: Vue SPA"] -->|HTTPS| N["nginx<br/>static files, security headers"]
  B -->|"login, PKCE"| K["Keycloak<br/>OIDC, roles"]
  N -->|/api| A["API<br/>JWT, size, type by content,<br/>SHA-256, answers 202"]
  A -->|"original"| S[("File storage<br/>immutable")]
  A -->|"invoice + job, atomic"| D[("PostgreSQL or MongoDB<br/>invoices, jobs, journal")]
  W["Worker, same image<br/>UBL, CII, Factur-X, PDF text, OCR (fake)<br/>business checks"] -->|"takes jobs, writes results"| D
  W -->|reads| S
```

## Main choices and why

- **Structured first, OCR last.** Belgium (Peppol, since 2026) and France (Factur-X, UBL and CII, since September 2026)
  push structured e-invoices, so exact parsing covers a growing share. OCR is a fallback behind an interface, faked here.
- **The database is the queue.** The invoice and its job are written atomically, so no job gets lost and there is no
  broker to run. Workers take jobs with `SKIP LOCKED` and a lease; when a worker dies, another takes over. Delivery is
  at least once; extraction depends only on the file, and a result without a valid lease is dropped.
- **Hexagonal modules.** The domain knows no Spring and no database. PostgreSQL and MongoDB are two adapters behind the
  same ports, and one shared test suite runs on both. PostgreSQL is the default: the data is relational, and
  transactions and a trigram index come for free. On MongoDB the job lives inside the invoice document.
- **Contract first.** `openapi.yaml` generates the server interfaces and the TypeScript client.
- **Content-addressed storage.** The SHA-256 is the key: the same file is stored once, and a stored file never changes.
- **Doubt goes to a person.** A wrong amount costs more than a review. Every issue has a code and a field; for PDF text
  each field has its own confidence. The threshold of 0.85 is a placeholder until there is labelled data.

## Security

- The API validates every JWT (signature, issuer, audience, expiry) and enforces the roles clerk, reviewer and auditor.
- The SPA uses Authorization Code + PKCE and keeps tokens in memory only. Production target: a backend-for-frontend, so
  that tokens never reach the browser.
- Uploads are hostile until proven otherwise: size limit, type detected from content, XML without DOCTYPE (no XXE),
  a page limit and a time limit for PDFs. Production adds a virus scan and workers isolated from the API.
- Originals are served as attachments with `nosniff`; strict CSP; one origin, so no CORS.
- A journal records uploads, views, downloads and results. Logs hold ids, not invoice data. Production adds TLS,
  encryption at rest and a secret manager.

## Deploy and run

- **Now:** docker compose with nginx, API + worker, Keycloak and the database. Containers do not run as root. Liveness
  and readiness probes, Prometheus metrics (queue age, dead jobs, review rate) on a separate port, JSON logs.
- **Production, on GCP:** Cloud Run for the API and, separately, the worker (CPU always allocated); Cloud SQL; Cloud
  Storage with a retention lock (WORM); Secret Manager; a load balancer with Cloud Armor; Keycloak on GKE or a managed
  IdP; Terraform. Document AI behind the OCR port.
- **To add:** CI with tests, contract check and image scan; backward-compatible migrations and rolling deploys;
  OpenTelemetry traces; alerts on queue age, dead jobs and a jump in the review rate.

## Keeping it fast as usage grows

- An upload only streams, hashes and enqueues, so its latency does not depend on extraction.
- API and worker are the same image with a switch, so they scale apart; workers scale on queue age.
- Search uses indexes and pages. Files never go through the database.
- Next, in this order: pre-signed URLs for downloads, a broker (Pub/Sub) fed by an outbox table when polling starts to
  load the database, read replicas and monthly partitions, OpenSearch only if people need to search the content.

## Assumptions and what I left out

- **Assumed:** one tenant, one invoice per file, files up to 20 MB, mostly Belgian and French suppliers.
- **Left out:** real OCR, the correction screen and reading the journal, invoice lines, supplier master data, a Peppol
  access point, ERP export, multi-tenancy, retention rules, long-term archiving with proof of integrity.

## How I used AI

> **TODO (Andrei):** what was generated with AI, what I wrote or changed myself, how I checked it, one suggestion I
> rejected and why.
