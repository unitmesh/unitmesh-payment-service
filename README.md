# UnitMesh Payment Service

`unitmesh-payment-service` is the authoritative financial core of the **UnitMesh** global virtual banking infrastructure. It owns virtual accounts, system and user-defined currencies, versioned exchange rates, an immutable double-entry ledger engine, virtual minting & burning, P2P & application transfers, currency conversions, transaction history, idempotency, audit logging, and the payment transactional outbox.

> **Important Legal & Non-Cryptocurrency Disclaimer:** UnitMesh is **NOT** a cryptocurrency, coin, blockchain, token offering, bank, or financial institution. It is strictly open-source double-entry virtual accounting software provided "AS IS" under the MIT License for education, gaming, SaaS credits, loyalty points, and developer testing. All balances represent closed-loop, non-redeemable virtual database units anchored on **`HTS` (UnitMesh HTS)** with **zero real-world monetary value** — no fiat money and no crypto assets.

### Seeded Virtual System Currencies (`dev` context)

| Code | Name | Symbol | Decimals | Rate to Base (`HTS`) |
|------|------|--------|----------|----------------------|
| `HTS` | UnitMesh HTS *(Base)* | `HTS` | 2 | `1.00 HTS` |
| `UMC` | UnitMesh Core Unit | `UMC` | 6 | `1 UMC = 10.00 HTS` |
| `UMX` | UnitMesh Credit | `UMX` | 2 | `1 UMX = 1.00 HTS` |
| `UMP` | UnitMesh Point | `UMP` | 0 | `1 UMP = 0.01 HTS` |
| `UMT` | UnitMesh Utility Unit | `UMT` | 4 | `1 UMT = 2.50 HTS` |

## Technology Stack

- **Java 21 LTS** & **Spring Boot 3.4.3**
- **MySQL 8.0+ (InnoDB, utf8mb4, UTC)** with **Liquibase** (YAML master + formatted SQL changesets)
- **Redis** for distributed per-principal rate limiting (with graceful in-memory fallback)
- **Nimbus JOSE + JWT** for dual-issuer local RS256 JWT validation (Identity JWKS + Platform JWKS)
- **Springdoc OpenAPI 3** (`/swagger-ui`, `/v3/api-docs`)
- **Spring Actuator + Micrometer + Prometheus** (`/actuator/health`, `/actuator/prometheus`)

## Architecture Highlights

- **Single Posting Path**: Every balance change (`MINT`, `BURN`, `TRANSFER`, `CURRENCY_CONVERSION`, `REVERSAL`, `ADJUSTMENT`) flows exclusively through `LedgerPostingService`.
- **Zero Floating-Point Math**: `DECIMAL(38,18)` in MySQL, `BigDecimal` in Java, and plain decimal strings in JSON. Excess fractional input digits are rejected (`400 INVALID_AMOUNT_PRECISION`) rather than silently rounded.
- **Deadlock-Free Pessimistic Locking**: Affected `account_balances` rows are locked via `SELECT ... FOR UPDATE` in deterministic ascending `account_id` order within a single MySQL transaction.
- **Database Isolation**: Owns `unitmesh_payment` exclusively; zero cross-service SQL or foreign keys. Local `user_status_cache` is synchronized via `identity.user.status_changed` internal events.

## Running Locally

### Prerequisites
- Java 21 + Maven 3.9 (or Docker)
- MySQL 8.0 (`unitmesh_payment` database)
- Redis 7 (optional; falls back to in-memory rate limiting if absent)

### Run Tests (Testcontainers MySQL)
```bash
mvn test
```

### Run Service (dev profile)
```bash
SPRING_PROFILES_ACTIVE=dev \
SPRING_DATASOURCE_URL="jdbc:mysql://localhost:3306/unitmesh_payment?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC" \
SPRING_DATASOURCE_USERNAME=unitmesh \
SPRING_DATASOURCE_PASSWORD=unitmesh \
mvn spring-boot:run
```

### API Documentation
- Live Service Docs (GitHub Pages): `https://unitmesh.github.io/unitmesh-payment-service/`
- Live Unified API Portal: `https://unitmesh.github.io/api/`
- Local Swagger UI: `http://localhost:8082/swagger-ui`
- Local OpenAPI JSON / YAML: `http://localhost:8082/v3/api-docs` & `http://localhost:8082/v3/api-docs.yaml`
- Committed OpenAPI 3.0 Spec: [`docs/openapi/openapi.yaml`](docs/openapi/openapi.yaml) & [`docs/openapi/openapi.json`](docs/openapi/openapi.json)

### OpenAPI Codegen & Contract Snapshot
- `openapi-generator-maven-plugin` generates typed Spring Boot 3 Java 21 API interfaces and models into `target/generated-sources/openapi` during `mvn compile` / `mvn test`.
- Re-export authoritative OpenAPI specs after intentional API changes:
```bash
mvn test -Dtest=OpenApiContractExportTest -Dunitmesh.export-openapi=true -Dopenapi.generator.maven.plugin.skip=true
```

## Documentation

- [Service Documentation Portal](https://unitmesh.github.io/unitmesh-payment-service/)
- [Interactive API Reference](https://unitmesh.github.io/unitmesh-payment-service/api/)
- [Ledger Accounting Specification](docs/LEDGER-SPEC.md)
- [Container Runtime Contract](docs/RUNTIME-CONTRACT.md)
- [OpenAPI Client Codegen Config](docs/openapi/codegen-config.yaml)
