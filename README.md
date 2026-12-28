# Invoice Intake Service

Upload supplier invoices, extract their data in the background, follow the status and find them again later.
Take-home exercise for Docbyte. Design and trade-offs: [docs/architecture.md](docs/architecture.md).

## What it does

- Accepts Peppol UBL 2.1, CII, Factur-X, PDF and scanned images (PNG, JPEG, TIFF), up to 20 MB per file.
- Reads structured invoices exactly, without OCR. PDFs with a text layer go through rules for French, Dutch and
  English labels. Scans go through an OCR port, which is **faked** in this MVP.
- Checks every invoice: totals add up, VAT number checksum (Belgium and France), duplicate supplier + invoice
  number, required fields, dates, confidence. Anything suspicious is marked `NEEDS_REVIEW`.
- Statuses: `RECEIVED` → `PROCESSING` → `EXTRACTED` | `NEEDS_REVIEW` | `FAILED`.
- Search by supplier (part of the name, or VAT number), invoice number, invoice date and status.

## Quick start

You need Docker with Compose 2.24 or newer. Everything is built inside Docker. Run the commands from the root of
the repository.

```bash
docker compose -f deploy/docker-compose.yml up --build
```

| URL                                       | What                                        |
|-------------------------------------------|---------------------------------------------|
| http://localhost:8080                     | web app                                     |
| http://localhost:8080/api/swagger-ui.html | API docs, rendered from the contract itself |
| http://localhost:8180                     | Keycloak (`admin` / `dev-only`)             |
| http://localhost:8081/actuator/health     | health; also `/metrics` and `/prometheus`   |

Development users, for local use only:

| User       | Password   | Can                                                       |
|------------|------------|-----------------------------------------------------------|
| `clerk`    | `clerk`    | upload and read                                           |
| `reviewer` | `reviewer` | upload and read; the correction screen is not built yet   |
| `auditor`  | `auditor`  | read only                                                 |

The same on MongoDB instead of PostgreSQL. It starts empty: the two databases do not share data.

```bash
DB=mongo docker compose -f deploy/docker-compose.yml --profile mongo up --build
```

Stop with Ctrl+C. To also delete all data:

```bash
docker compose -f deploy/docker-compose.yml --profile mongo down -v
```

## Try it with curl

You need `curl` and `jq`.

```bash
# 1. Get a token for the script client. It is valid for 5 minutes.
TOKEN=$(curl -s http://localhost:8180/realms/invoices/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=invoice-cli -d client_secret=dev-only \
  | jq -r .access_token)

# 2. Upload an invoice: 202 Accepted with its id
ID=$(curl -s -H "Authorization: Bearer $TOKEN" \
  -F file=@samples/peppol-ubl-invoice.xml \
  http://localhost:8080/api/invoices | jq -r .id)

# 3. A moment later the worker is done: status, extracted data, issues
sleep 3
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/invoices/$ID | jq

# 4. Upload the same file again: 200 and the same id (recognized by its SHA-256)
curl -s -w "%{http_code}\n" -H "Authorization: Bearer $TOKEN" \
  -F file=@samples/peppol-ubl-invoice.xml http://localhost:8080/api/invoices

# 5. Another file with the same supplier and number: NEEDS_REVIEW, DUPLICATE
DUPLICATE=$(curl -s -H "Authorization: Bearer $TOKEN" \
  -F file=@samples/duplicate-number.xml http://localhost:8080/api/invoices | jq -r .id)
sleep 3
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/invoices/$DUPLICATE | jq '{status, issues}'

# 6. Find it when the supplier calls
curl -s -G -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/invoices \
  --data-urlencode "supplier=Peeters" \
  --data-urlencode "from=2026-11-01" --data-urlencode "to=2026-11-30" | jq

# 7. Download the original file, byte for byte
curl -s -o /tmp/original.xml -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/invoices/$ID/file
cmp /tmp/original.xml samples/peppol-ubl-invoice.xml && echo "identical"

# 8. A scan goes through the fake OCR: PROCESSING for a few seconds, then a made-up result
SCAN=$(curl -s -H "Authorization: Bearer $TOKEN" \
  -F file=@samples/scan-invoice.png http://localhost:8080/api/invoices | jq -r .id)
sleep 2
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/invoices/$SCAN | jq .status
sleep 6
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/invoices/$SCAN | jq .status
```

## Sample files

All data is made up. `SamplesIT` checks this table.

| File                     | Expected result                                                       |
|--------------------------|-----------------------------------------------------------------------|
| `peppol-ubl-invoice.xml` | `EXTRACTED`                                                           |
| `cii-invoice.xml`        | `EXTRACTED`                                                           |
| `factur-x-invoice.pdf`   | `EXTRACTED`, from the XML inside the PDF/A-3                          |
| `text-invoice.pdf`       | `EXTRACTED`, from the text layer (Dutch)                              |
| `scan-invoice.png`       | `EXTRACTED` by the fake OCR: the values are not the ones in the image |
| `wrong-total.xml`        | `NEEDS_REVIEW`: `TOTAL_MISMATCH`                                      |
| `invalid-vat.xml`        | `NEEDS_REVIEW`: `VAT_CHECKSUM` (BE 0000.000.000)                      |
| `duplicate-number.xml`   | `NEEDS_REVIEW`: `DUPLICATE`, when `peppol-ubl-invoice.xml` came first |

## API

The contract is [contract/openapi.yaml](contract/openapi.yaml); the server interfaces and the TypeScript client are
generated from it. Errors are RFC 9457 problem details.

| Method and path             | Purpose                                                              |
|-----------------------------|----------------------------------------------------------------------|
| `POST /invoices`            | upload (multipart field `file`): 202, or 200 when the file is known  |
| `GET /invoices/{id}`        | status, extracted data, issues                                       |
| `GET /invoices`             | search: `supplier`, `number`, `from`, `to`, `status`, `sort`, `page`, `size` |
| `GET /invoices/{id}/file`   | the original file                                                    |

## Repository

```text
contract/      openapi.yaml and code generation
backend/       domain, application, adapters (web, postgres, mongo, storage, extraction), app
frontend/      Vue 3 + Vite, client generated from the contract
deploy/        docker compose, Keycloak realm, nginx
samples/       made-up invoices
docs/          architecture
```

`domain` depends on nothing, `application` only on `domain`, the adapters on `application`; `app` puts them together.

## Build and test

You need a JDK to start Gradle (it downloads JDK 25 itself when needed) and Docker for Testcontainers.

```bash
./gradlew build
```

This generates the code from the contract, compiles, and runs the unit and integration tests. The integration tests
use real databases: the port, flow, concurrency and actuator tests run on both PostgreSQL and MongoDB.

To run the backend from the sources, start only its neighbours in Docker:

```bash
docker compose -f deploy/docker-compose.yml up -d postgres keycloak
```

```bash
./gradlew :backend:app:bootRun --args='--spring.profiles.active=postgres,local'
```

The web app with hot reload, on http://localhost:5173 (Node 24; needs the backend from the step above):

```bash
./gradlew :contract:generateWebClient && cd frontend && npm ci && npm run dev
```

Frontend tests: `npm test` in `frontend/`. They also run in the Docker build.

## Configuration

| Environment variable            | Default     | Meaning                                                    |
|---------------------------------|-------------|------------------------------------------------------------|
| `SPRING_PROFILES_ACTIVE`        | `postgres`  | `postgres` or `mongo`                                      |
| `SPRING_DATASOURCE_URL`         | see compose | PostgreSQL address, with `_USERNAME` and `_PASSWORD`       |
| `SPRING_MONGODB_URI`            | see compose | MongoDB address; no replica set needed                     |
| `APP_STORAGE_FS_ROOT`           | `/data/files` | where files are stored                                   |
| `APP_WORKER_ENABLED`            | `true`      | run the background worker in this process                  |
| `APP_WORKER_BATCH_SIZE`         | `5`         | jobs one process handles at a time                         |
| `APP_WORKER_LEASE`              | `2m`        | after this time another worker takes over a job            |
| `APP_EXTRACTION_TIMEOUT`        | `60s`       | limit for one document; must be shorter than the lease     |
| `APP_EXTRACTION_REVIEW_THRESHOLD` | `0.85`    | a lower confidence goes to `NEEDS_REVIEW`                  |
| `APP_UPLOAD_MAX_SIZE`           | `20MB`      | file limit; a higher one also needs `APP_UPLOAD_MAX_REQUEST_SIZE` and nginx |
| `APP_SECURITY_ISSUER`           | see compose | what the token must name: Keycloak as the browser sees it  |
| `APP_SECURITY_JWK_SET_URI`      | see compose | where the backend fetches the signing keys                 |

## Known limitations

- OCR is faked: it waits 3 to 5 seconds and returns made-up values that depend only on the file.
- No correction screen yet, so `reviewer` can do the same as `clerk`. The journal of actions is written, but there is
  no screen or endpoint to read it.
- The amount due is compared with net + VAT, so an invoice with a prepayment goes to review as `TOTAL_MISMATCH`.
- On MongoDB a crash at the wrong moment can lose a journal entry (never an invoice or a job), and a search by part of
  a supplier name reads more than on PostgreSQL, which has a trigram index for it.
- No invoice lines, supplier master data, ERP export or virus scan. Single tenant. Status updates by polling.
- The browser keeps the access token in memory; production should use a backend-for-frontend.
- Passwords and secrets in this repository are development values, and all ports are bound to this machine only.

## Use of AI

See [docs/architecture.md](docs/architecture.md), section "How I used AI".

## License

[AGPL-3.0](LICENSE.txt)
