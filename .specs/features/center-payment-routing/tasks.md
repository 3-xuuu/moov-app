# Center payment routing tasks

## Test Coverage Matrix

| Requirement | Layer | Test class | Expected assertion |
| --- | --- | --- | --- |
| PAY-01 | Integration | `CenterRegistrationIT`, `BrandingIT` | Default `VN`; reject invalid country; OWNER update persists country. |
| PAY-02 | Integration | `TopupIT` | `VN` snapshots VNPAY/VND; non-VN snapshots PAYPAL/USD. |
| PAY-03 | Unit + integration | `PaypalGatewayTest`, `PaypalSettlementIT` | Only verified capture/webhook invokes settled result. |
| PAY-04 | Integration | `PaypalSettlementIT` | Invalid and mismatched results add no ledger row; duplicate adds once. |
| PAY-05 | Integration | `TopupReconcilerIT` | Claimed order selects its stored gateway; inconclusive leaves balance unchanged. |

## Gate Check Commands

- Quick: `bash ./gradlew test --tests '<test class>'`
- Build: `bash ./gradlew test`

## Execution Plan

### Phase 1: Route foundation

```text
T1
```

### Phase 2: Provider abstraction

```text
T1 -> T2
```

### Phase 3: PayPal settlement

```text
T2 -> T3
```

### Phase 4: Reconciliation

```text
T3 -> T4
```

## Task Breakdown

## T1: Persist billing country and route contract

**Depends on:** none

**Where:** `api/src/main/java/com/moovpark/moovapp/center/internal/Center.java`

**Tests:** Registration defaults to `VN`; OWNER input validates country and preserves its own center boundary.

**Gate:** Build

**Done when:** PAY-01 maps to integration assertions.

**Status:** Complete. `CenterRegistrationIT` asserts default `VN`; `BrandingIT` asserts OWNER-only ISO-country update and lowercase rejection.

## T2: Persist provider and money snapshots

**Depends on:** T1

**Where:** `api/src/main/java/com/moovpark/moovapp/payment/internal/PaymentGateway.java`

**Tests:** A VNPAY order stores provider, VND currency, VND×100 minor amount, and its provider reference.

**Gate:** Build

**Done when:** Existing VNPAY settlement compares the stored minor amount instead of recalculating it.

**Status:** Complete. `TopupIT` asserts every VNPAY snapshot field; `TopupService` settles against `amount_minor`.

## T3: Add PayPal Orders v2 adapter and callbacks

**Depends on:** T2

**Where:** `api/src/main/java/com/moovpark/moovapp/payment/internal/PaypalGateway.java`

**Tests:** Route a non-VN center to USD/PayPal; create approval URL, capture after return, verified webhook, invalid webhook, amount mismatch, duplicate settlement.

**Gate:** Build

**Done when:** PAY-03 and PAY-04 map to gateway and integration assertions.

## T4: Reconcile per provider and update B21 progress

**Depends on:** T3

**Where:** `api/src/main/java/com/moovpark/moovapp/payment/internal/TopupReconciler.java`

**Tests:** Pending VNPAY and PayPal orders query their own provider; inconclusive result changes no balance.

**Gate:** Build

**Done when:** PAY-05 maps to integration assertions and GĐ2 progress is current.
