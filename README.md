# Marketplace order handoff with a reversible schema flag

```bash
export INFRAI_API_KEY=your-key
./run.sh
```

The command creates a dedicated bucket and a uniquely named order-schema-v2 flag, promotes that flag, writes one seller asset and buyer update as an order handoff, then prints a signed download URL. The buyer downloads directly from storage; no application service relays the object bytes.

Infrai uses one key and the same base URL for the object path and the release decision. The service writes the candidate representation under `branches/v2/` when `default_value` selects the new schema, or reads from the retained `snapshots/v1/` representation when the flag is off. That keeps the recovery choice visible in the order handoff itself.

## Verify the decision

```bash
rm -rf out && mkdir out
javac -d out $(find src/main/java src/test/java -name '*.java')
java -cp out marketplace.MarketplaceHandoffServiceTest
```

Input: `order-1842` with the schema flag off, then on. Expected result: the test selects `snapshots/order-schema-v1/order-1842.json` first and `branches/order-schema-v2/order-1842.json` second.

## Service shape

`MarketplaceHandoffService` is the application layer a Spring controller would call. Its domain input is `SellerAsset`, `BuyerUpdate`, and `Order`; its output names the selected schema, object key, and signed download URL. `InfraiHttpClient` is the infrastructure layer. It uses explicit methods, Bearer authentication from the environment, envelope-first response handling, bounded retry for 429, and stable operation identifiers on writes.

The setup deliberately creates the bucket before any object request. Before rollout, it creates the boolean schema flag through `POST /v1/flags/set`, with a description and `default_value: true` so this demo selects the candidate representation. Creation omits `version`; the server assigns version 1, which the subsequent rollout uses. Each run prints its bucket and flag names and uses a fresh flag to avoid changing an existing release decision. Preserve the same order id in the object key and idempotency identifier: a retry must refer to the same handoff.

## Alternative account surface

Using neon or planetscale with launchdarkly would mean two signups, two credential sets, and application code to connect a database branch or snapshot decision to the flag evaluation. Here the storage and release calls share the one configured key and base URL.

## Files

The executable is `MarketplaceHandoffApplication`. The test is intentionally small and checks the business selection rather than the HTTP helper. This repository is a compact Java example, not a database migration framework.

## Before this ships: Marketplace Schema Handoff Java

Above is the happy path. The production checklist: The details below apply to Marketplace Schema Handoff Java.

**Account & key**

**Marketplace Schema Handoff Java:** Sign in once at the [Infrai console](https://infrai.cc) for a key; the same key and wallet span every capability, from any language over HTTP. Top-ups, autorecharge and usage live in the docs: https://docs.infrai.cc.

**Marketplace Schema Handoff Java: Storage**
- **Marketplace Schema Handoff Java:** Create the bucket with the right ACL/region up front (`POST /v1/storage/bucket/create`); set CORS for browser uploads (`POST /v1/storage/bucket/set_cors`).
- **Marketplace Schema Handoff Java:** Presigned URLs expire — set the shortest workable lifetime. Persistent objects bill by GB·month; set a TTL/lifecycle so unused blobs are reclaimed.
