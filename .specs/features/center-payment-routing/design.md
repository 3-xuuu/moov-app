# Center payment routing design

## Decision

Persist `centers.billing_country`. Route each center-credit order at creation: `VN` uses VNPAY in VND; any other ISO country uses PayPal in USD.

## Data

`topup_orders` gains `provider`, `currency`, `amount_minor`, and `provider_ref`. Existing VNPAY rows backfill to `VNPAY`, `VND`, `amount_vnd * 100`, and their UUID reference. New rows keep `amount_vnd` for historical reports and use the new snapshot fields for provider verification.

## Components

- `PaymentGateway`: provider identity, checkout creation, capture/verify/query APIs.
- `VnPayGateway`: existing behavior behind provider selection.
- `PaypalGateway`: Orders v2 OAuth, create order, capture, webhook verification, and order lookup.
- `TopupService`: chooses gateway from stored route; settles only against stored provider/currency/minor amount.
- `PaypalController`: return capture and webhook endpoints, exempt from origin checking but verified by PayPal.
- `TopupReconciler`: selects gateway per claimed order.

## Safety

- No provider callback trusts query parameters or browser state.
- Settlement locks the local order and preserves existing ledger idempotency.
- External HTTP occurs outside DB transactions.
- Provider credentials and webhook headers are never logged.
