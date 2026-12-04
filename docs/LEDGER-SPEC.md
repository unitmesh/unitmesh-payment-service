# UnitMesh Ledger Accounting Specification

> **Virtual Units Only**: UnitMesh does not use real-world fiat currencies. The system base virtual accounting unit is **`HTS`** (*UnitMesh HTS — Hỗ Trợ Số*, 2 decimal places), alongside virtual system currencies `UMC`, `UMX`, `UMP`, `UMT`, and user-defined custom currencies. All balances are non-redeemable and have zero real-world monetary value.

## 1. Core Invariants

1. **Balanced Per Currency**: Every `POSTED` (and `REVERSED`) transaction satisfies `SUM(DEBIT) == SUM(CREDIT)` independently for every currency involved.
2. **Strictly Positive Entry Amounts**: `ledger_entries.amount > 0` (enforced in application code and by MySQL `CHECK` constraint). Direction is exclusively carried by `entry_type` (`DEBIT` | `CREDIT`).
3. **Immutability**: Once a transaction transitions `PENDING -> POSTED`, its `ledger_entries` are immutable (`@Immutable`, `updatable = false`). Corrections are always new `REVERSAL` or `ADJUSTMENT` transactions.
4. **Single Atomic Boundary**: Validation, row locking (`SELECT ... FOR UPDATE`), transaction + entries insertion, balance check, `account_balances` projection update, `idempotency_records` persistence, and `payment_outbox_events` insertion execute in ONE local MySQL transaction.
5. **Non-Negative User Balances**: User and application account projections (`account_balances.available_balance`) never go negative, enforced under pessimistic row lock AND by `CHECK (available_balance >= 0)`. System ledger accounts (`ISSUANCE`, `FX_POSITION`, `ADJUSTMENT`) are exempt.
6. **Deterministic Lock Ordering**: Affected `account_balances` rows are always locked in ascending `account_id` order (`ORDER BY account_id ASC`) to prevent deadlocks under concurrent bidirectional transfers.
7. **Idempotent Posting**: Scoped to `(principal_type, principal_id, endpoint, idem_key)` with 24-hour retention. Matching payload hash replays the stored response; mismatched payload hash returns `409 IDEMPOTENCY_KEY_REUSED`.

## 2. Sign Conventions

- **User / Application Accounts**: Credit-normal (`displayed balance = SUM(CREDIT) - SUM(DEBIT)`).
- **ISSUANCE (per currency)**: Debit-normal for minting, credit-normal for burning. Net issued supply = `SUM(DEBIT) - SUM(CREDIT)`.
- **FX_POSITION (per currency)**: Absorbs multi-currency legs and any `HALF_UP` rounding residue during conversions.
- **ADJUSTMENT (per currency)**: Contra account for explicit admin adjustments (mandatory `reason` + audit record).

## 3. Posting Templates

| Transaction Type | Entries | Notes |
|------------------|---------|-------|
| `MINT` | `DEBIT ISSUANCE(ccy) A`; `CREDIT user(ccy) A` | Policy & optional custom `max_supply` validated under lock |
| `BURN` | `DEBIT user(ccy) A`; `CREDIT ISSUANCE(ccy) A` | Owner-controlled supply reduction |
| `TRANSFER` | `DEBIT sender(ccy) A`; `CREDIT receiver(ccy) A` | Same currency; checks active accounts & transferability |
| `CURRENCY_CONVERSION` | `DEBIT user_src(ccy1) A1`; `CREDIT FX_POSITION(ccy1) A1`; `DEBIT FX_POSITION(ccy2) A2`; `CREDIT user_tgt(ccy2) A2` | Direct rate preferred else via-base with single final `HALF_UP` rounding |
| `REVERSAL` | Exact inverse (`DEBIT <-> CREDIT`) of original transaction entries | Marks original `REVERSED`; rejects double reversal (`409 TRANSACTION_ALREADY_REVERSED`) |
| `ADJUSTMENT` | `DEBIT/CREDIT user(ccy) A` paired with `CREDIT/DEBIT ADJUSTMENT(ccy) A` | Admin-only, mandatory `reason` |

## 4. Projection Verification & Repair

`POST /api/v1/admin/ledger/rebuild-projections` recomputes `SUM(CREDIT) - SUM(DEBIT)` across all committed (`POSTED`, `REVERSED`) `ledger_entries` per user account and compares against `account_balances`:
- **Dry-run (`repair=false`, default)**: Reports drift count, per-account expected vs actual balances, and any unbalanced transactions without mutating state.
- **Repair (`repair=true` + mandatory `reason`)**: Locks drifted `account_balances` rows, updates them to the exact ledger sum, and writes an audit record.
