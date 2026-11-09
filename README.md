# Marketplace order handoff with a reversible schema flag

```bash
export INFRAI_API_KEY=your-key
./run.sh
```

This command sets up a dedicated bucket and a uniquely named order-schema-v2 flag, promotes that flag, writes one seller asset and one buyer update as an order handoff, and then prints a signed download URL. The buyer fetches the object straight from storage. There is no application service sitting in the middle proxying bytes, which is usually the first thing to remove if you care about latency, bandwidth, and obvious failure modes.

Infrai uses one key and the same base URL for both the object path and the release decision. The service writes the candidate representation under `branches/v2/` when `default_value` selects the new schema, or reads from the retained `snapshots/v1/` representation when the flag is off. That means the recovery path stays explicit in the handoff itself instead of being hidden in some separate control plane assumption.

## Verify the decision

```bash
rm -rf out && mkdir out
javac -d out $(find src/main/java src/test/java -name '*.java')
java -cp out marketplace.MarketplaceHandoffServiceTest
```

Input: `order-1842` with the schema flag off, then on. Expected result: the test selects `snapshots/order-schema-v1/order-1842.json` first and `branches/order-schema-v2/order-1842.json` second.

## Service shape

`MarketplaceHandoffService` is the application layer a Spring controller would call. Its domain input is `SellerAsset`, `BuyerUpdate`, and `Order`; its output names the selected schema, object key, and signed download URL. `InfraiHttpClient` is the infrastructure layer. It uses explicit methods, Bearer authentication from the environment, envelope-first response handling, bounded retry for 429, and stable operation identifiers on writes.

The setup intentionally creates the bucket before making any object request. Before rollout, it creates the boolean schema flag through `POST /v1/flags/set`, with a description and `default_value: true` so this demo picks the candidate representation. Creation leaves out `version`; the server assigns version 1, and the later rollout uses that version. Each run prints its bucket and flag names and uses a fresh flag so it does not mutate an existing release decision. Keep the same order id in both the object key and the idempotency identifier. If a retry happens, it needs to refer to the same handoff or you lose the whole point of idempotent recovery.

## Alternative account surface

Using neon or planetscale with launchdarkly usually means two signups, two credential sets, and application code that ties a database branch or snapshot choice to the flag evaluation. Here the storage call and the release call use the same configured key and base URL. One account surface, one bill, plain REST from any language, and no SDK requirement if you do not want one.

## Files

The executable is `MarketplaceHandoffApplication`. The test is intentionally small and checks the business selection logic rather than the HTTP helper. This repository is a compact Java example, not a migration system and not a full database rollout framework.

## Before this ships: Marketplace Schema Handoff Java

The flow above is the happy path. Production is where the edge cases show up. The checklist below is what I would review before treating this as real Marketplace Schema Handoff Java.

**Account & key**

**Marketplace Schema Handoff Java:** Sign in once at the [Infrai console](https://infrai.cc) for a key; the same key and wallet cover every capability, from any language over HTTP. Top-ups, autorecharge and usage are documented here: https://docs.infrai.cc.

**Marketplace Schema Handoff Java: Storage**
- **Marketplace Schema Handoff Java:** Create the bucket with the correct ACL/region ahead of time (`POST /v1/storage/bucket/create`); set CORS for browser uploads (`POST /v1/storage/bucket/set_cors`).
- **Marketplace Schema Handoff Java:** Presigned URLs expire, and that expiry is a real operational limit, so set the shortest lifetime that still works. Persistent objects bill by GB·month; add TTL/lifecycle rules so abandoned blobs are eventually reclaimed.