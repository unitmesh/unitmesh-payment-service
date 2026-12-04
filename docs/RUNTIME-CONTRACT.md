# UnitMesh Payment Service — Runtime Contract

**OCI Image**: `ghcr.io/unitmesh/unitmesh-payment-service:1.0.0`

## Deployment Scope Notice

UnitMesh distributes source code, independently versioned OCI container images, and a local `unitmesh-compose` Docker Compose setup only.
**Kubernetes manifests, Helm charts, Kustomize overlays, ArgoCD applications, and GitOps repositories are explicitly NOT supplied by this project.**
Operators deploying to Kubernetes, Nomad, ECS, or ArgoCD build their own orchestrator configuration from this runtime contract. This service makes no runtime assumptions about Kubernetes or ArgoCD.

## Ports

| Port | Protocol | Purpose |
|------|----------|---------|
| `8082` | HTTP | REST API (`/api/v1/**`), internal service API (`/internal/v1/**`), OpenAPI (`/swagger-ui`, `/v3/api-docs`), Actuator (`/actuator/**`) |

## Health & Readiness Endpoints

| Endpoint | Auth | Purpose |
|----------|------|---------|
| `GET /actuator/health/liveness` | Public | Process liveness probe |
| `GET /actuator/health/readiness` | Public | Readiness probe (verifies MySQL connectivity) |
| `GET /actuator/info` | Public | Build & service metadata |
| `GET /actuator/prometheus` | Public | Prometheus metrics scrape endpoint |
| `GET /actuator/metrics` | `ADMIN` role | Detailed Micrometer metrics |

### Custom Metrics
- `unitmesh.ledger.posting.latency` (Timer)
- `unitmesh.ledger.posting.failures` (Counter, tagged by `code`)
- `unitmesh.idempotency.hits` (Counter)
- `unitmesh.ratelimit.rejects` (Counter)

## Environment Variables & Secrets

| Variable | Required | Default | Description |
|----------|----------|---------|-------------|
| `SERVER_PORT` | No | `8082` | HTTP listen port |
| `SPRING_PROFILES_ACTIVE` | No | `prod` | Active Spring profile (`dev`, `test`, `prod`) |
| `SPRING_DATASOURCE_URL` | Yes | `jdbc:mysql://localhost:3306/unitmesh_payment?...` | Dedicated MySQL 8 JDBC URL (`serverTimezone=UTC`) |
| `SPRING_DATASOURCE_USERNAME` | Yes | `unitmesh` | MySQL username |
| `SPRING_DATASOURCE_PASSWORD` | **Secret** | — | MySQL password |
| `SPRING_LIQUIBASE_ENABLED` | No | `true` | Set `false` in prod to execute migrations as a separate pre-deploy job |
| `SPRING_LIQUIBASE_CONTEXTS` | No | `required` | Use `required` in prod; `required,dev` in local dev |
| `SPRING_DATA_REDIS_HOST` | No | `localhost` | Redis host for distributed rate limiting |
| `SPRING_DATA_REDIS_PORT` | No | `6379` | Redis port |
| `SPRING_DATA_REDIS_PASSWORD` | Secret (opt) | `""` | Redis password if enabled |
| `UNITMESH_JWT_ISSUER` | Yes | `http://unitmesh-identity-service:8081` | Trusted Identity Service JWT `iss` |
| `UNITMESH_IDENTITY_JWKS_URL` | Yes | `http://unitmesh-identity-service:8081/.well-known/jwks.json` | Identity JWKS endpoint (cached locally) |
| `UNITMESH_PLATFORM_JWT_ISSUER` | Yes | `http://unitmesh-platform-service:8083` | Trusted Platform Service Project JWT `iss` |
| `UNITMESH_PLATFORM_JWKS_URL` | Yes | `http://unitmesh-platform-service:8083/.well-known/jwks.json` | Platform JWKS endpoint (cached locally) |
| `UNITMESH_JWKS_CACHE_TTL_SECONDS` | No | `300` | Local JWKS cache TTL (unknown `kid` triggers immediate refresh) |
| `UNITMESH_INTERNAL_SERVICE_TOKEN` | **Secret** | — | Shared token authenticating `/internal/v1/**` calls |
| `UNITMESH_IDENTITY_URL` | No | `http://unitmesh-identity-service:8081` | Identity Service base URL for uncached username fallback |
| `UNITMESH_PLATFORM_URL` | No | `http://unitmesh-platform-service:8083` | Platform Service base URL for outbox event delivery |
| `UNITMESH_BOOTSTRAP_BASE_CURRENCY` | First-run prod | `HTS` | Base virtual currency code bootstrapped if `currencies` table is empty (default `HTS` — UnitMesh HTS / Hỗ Trợ Số; non-redeemable virtual unit) |
| `UNITMESH_BOOTSTRAP_BASE_CURRENCY_NAME` | No | `UnitMesh HTS` | Name for bootstrapped base virtual currency |
| `UNITMESH_BOOTSTRAP_BASE_CURRENCY_SYMBOL` | No | `HTS` | Symbol for bootstrapped base virtual currency |
| `UNITMESH_BOOTSTRAP_BASE_CURRENCY_DECIMALS` | No | `2` | Decimal places (0-18) for bootstrapped base virtual currency |
| `UNITMESH_OUTBOX_ENABLED` | No | `true` | Enable scheduled outbox dispatcher |
| `UNITMESH_RATE_LIMIT_ENABLED` | No | `true` | Enable per-principal rate limiting |
| `UNITMESH_RATE_LIMIT_MONEY_RPM` | No | `120` | Per-principal requests/minute for money mutations |
| `UNITMESH_CORS_ALLOWED_ORIGINS` | No | `http://localhost:3000,http://localhost:8080` | Comma-separated CORS origins |

## Database & Startup Behavior

- Requires a dedicated **MySQL 8.0+** database (`unitmesh_payment`, InnoDB, `utf8mb4`, UTC).
- Does **not** require `unitmesh-identity-service` or `unitmesh-platform-service` to be online at boot or during ledger postings.
- Outbox events queue durably in `payment_outbox_events` and retry with exponential backoff until Platform Service acknowledges them.

## Compatible Service Versions

| Service | Compatible Version |
|---------|--------------------|
| `unitmesh-identity-service` | `1.0.x` |
| `unitmesh-platform-service` | `1.0.x` |
| `unitmesh-web` | `1.0.x` |
