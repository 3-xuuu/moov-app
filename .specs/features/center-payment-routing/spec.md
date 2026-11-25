# Center payment routing specification

## Problem Statement

Centers in Vietnam use VNPAY, while centers outside Vietnam need PayPal. The system currently stores only the interface locale and all center credit orders assume VND and VNPAY.

## Goals

- [ ] Route center credit payments from a persisted billing country.
- [ ] Keep all settlement paths idempotent and server-verified.

## Out of Scope

| Feature | Reason |
| --- | --- |
| Stripe and VietQR | Deferred by product decision. |
| Parent AI Credit payments | Existing VNPAY flow remains unchanged. |
| Payment UI | Scheduled in A7. |

---

## Assumptions & Open Questions

| Assumption / decision | Chosen default | Rationale | Confirmed? |
| --- | --- | --- | --- |
| Existing centers | `billing_country = VN` | Current product operates in Vietnam; preserves active VNPAY behavior. | yes |
| Country input | ISO 3166-1 alpha-2, set during registration and editable by OWNER | Locale is language, not a billing jurisdiction. | yes |
| Non-Vietnam currency | USD, snapshot in cents using `topup.usd_cents_per_credit` | Existing B21 plan requires USD pricing. | yes |
| PayPal capture | Server captures only after a buyer returns; webhook and reconciliation verify independently | Matches PayPal Orders v2 and prevents client-side settlement. | yes |
| PayPal configuration | Disabled until client ID, secret, webhook ID are configured | Credentials are deployment configuration. | yes |

**Open questions:** none - all resolved or logged above.

---

## User Stories

### P1: Country-routed center top-up

**User Story**: As a center owner, I want the correct payment provider for my billing country so that I can buy center credit.

**Why P1**: Center credit cannot be bought internationally with VNPAY alone.

**Acceptance Criteria**:

1. WHEN a center is registered without a billing country THEN the system SHALL store `VN`.
2. WHEN an OWNER changes its center billing country THEN the system SHALL accept only an uppercase ISO 3166-1 alpha-2 value.
3. WHEN an OWNER creates a center-credit order for `VN` THEN the system SHALL create a VNPAY VND order.
4. WHEN an OWNER creates a center-credit order for any country other than `VN` THEN the system SHALL create a PayPal USD order.
5. The system SHALL snapshot provider, currency, and minor amount on every center-credit order.

**Independent Test**: Create orders for `VN` and `US`; assert their provider, currency, amount, and checkout URL source.

### P1: Verified PayPal settlement

**User Story**: As Moov App, I want to settle PayPal orders only from verified provider state so that credit is never granted from forged requests.

**Why P1**: Credit is balance-affecting and immutable ledger data.

**Acceptance Criteria**:

1. WHEN PayPal redirects a buyer back with an approved order THEN the system SHALL capture that provider order server-side before settling credit.
2. WHEN a PayPal webhook arrives THEN the system SHALL verify it through PayPal before settling credit.
3. IF provider, currency, or minor amount differs from the stored order THEN the system SHALL not add credit.
4. WHILE an order is already `PAID` THEN the system SHALL not add credit again.
5. IF PayPal is not configured THEN the system SHALL not offer or create a PayPal order.

**Independent Test**: Feed completed, duplicate, invalid, and amount-mismatched PayPal results through settlement and assert ledger state.

### P2: Provider reconciliation

**User Story**: As an operator, I want pending orders reconciled against their own provider so that missed webhooks do not lose paid credit.

**Why P2**: Webhooks are delivery-at-least-once, not a source of exclusive truth.

**Acceptance Criteria**:

1. WHEN the reconciliation job claims a pending order THEN the system SHALL query that order's stored provider.
2. IF a provider query fails or is inconclusive THEN the system SHALL leave the order balance unchanged.

**Independent Test**: Claim VNPAY and PayPal pending orders and assert the matching gateway is queried.

## Edge Cases

- IF a payment request attempts a provider inconsistent with the center billing country THEN the system SHALL reject it.
- IF a duplicate request reuses an existing request ID with different credit quantity, provider, or country route THEN the system SHALL return `409 IDEMPOTENCY_KEY_REUSED`.
- IF an existing non-Vietnam center lacks valid USD price configuration THEN the system SHALL return `503 PAYMENT_NOT_CONFIGURED` and create no order.

## Requirement Traceability

| Requirement ID | Story | Phase | Status |
| --- | --- | --- | --- |
| PAY-01 | Country-routed center top-up | Verified | Complete |
| PAY-02 | Country-routed center top-up | Implementing | Pending |
| PAY-03 | Verified PayPal settlement | Tasks | Pending |
| PAY-04 | Verified PayPal settlement | Tasks | Pending |
| PAY-05 | Provider reconciliation | Tasks | Pending |

**Coverage:** 5 total, 0 mapped to tasks, 5 unmapped.

## Success Criteria

- [ ] A Vietnam and a non-Vietnam center can create only their assigned payment route.
- [ ] Verified payment settles credit exactly once.
