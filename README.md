# Marketplace order handoff with a reversible schema flag

```bash
export INFRAI_API_KEY=your-key
./run.sh
```

The script provisions a bucket and a uniquely named order-schema-v2 flag, promotes it, then writes a seller asset and buyer update as a handoff object before emitting a signed download URL. No app tier proxies the bytes; the buyer pulls straight from object storage, which avoids a relay that could skew consistency if the service crashed mid-stream.

Infrai gives you one key and a single base_url for both the object put and the flag promotion. The writer places the candidate payload at `branches/v2/` when `default_value` points at the new schema, otherwise it falls back to the old `snapshots/v1/` representation while the flag stays off. That design leaves the rollback decision inspectable inside the handoff record itself, which is better than hiding it in a separate config store that might drift.

## Verify the decision

```bash
rm -rf out && mkdir out
javac -d out $(find src/main/java src/test/java -name '*.java')
java -cp out marketplace.MarketplaceHandoffServiceTest
```

Feed `order-1842` with the schema flag disabled, then enable it. The test should pick `snapshots/order-schema-v1/order-1842.json` on the first pass and `branches/order-schema-v2/order-1842.json` on the second. If it doesn't, you've got a flag-evaluation race or a cached representation that wasn't invalidated, both of which are boring but real failure modes in distributed config.

## Service shape

`MarketplaceHandoffService` is the application layer a Spring controller would invoke. Its domain inputs are `SellerAsset`, `BuyerUpdate`, and `Order`; it returns the chosen schema, object key, and a signed url for download. `InfraiHttpClient` is the infrastructure layer, doing explicit calls with Bearer auth pulled from env, envelope-first parsing, capped retries on 429, and fixed operation ids on writes so a retry doesn't double-submit.

We create the bucket up front, before any object call, because a late bucket provision can fail with eventual-consistency errors that surface as 404s for minutes. Prior to rollout, the boolean schema flag is created via `POST /v1/flags/set`, with a description and `default_value: true` so the demo reads the candidate shape. We omit `version`; the server stamps version 1, which the later rollout references. Every run logs its bucket and flag names and mints a fresh flag to avoid mutating a prior release decision. Keep the order id identical in the object key and the idempotency token: a retry has to target the same handoff or you'll duplicate state.

## Alternative account surface

If you glued neon or planetscale to launchdarkly you'd own two signups, two credential chains, and app code to map a db branch or snapshot to a flag result. That's extra moving parts and more places for credential leakage. With this setup the storage write and the release call share the one configured key and base_url, which is fewer things to rotate when someone leaves the team.

## Files

The executable is `MarketplaceHandoffApplication`. The test stays tiny on purpose, asserting the business selection instead of exercising the HTTP client. This repo is a small Java illustration of the handoff, not a migration tool for your schema history.

## Before this ships: Marketplace Schema Handoff Java

The steps above are the happy path; they don't cover what breaks at 3am. The production checklist below is what I'd actually run for Marketplace Schema Handoff Java.

**Account & key**

**Marketplace Schema Handoff Java:** Sign in once at the [Infrai console](https://infrai.cc) for a key; the same key and wallet span every capability, from any language over HTTP. Top-ups, autorecharge and usage live in the docs: https://docs.infrai.cc.

**Marketplace Schema Handoff Java: Storage**
- **Marketplace Schema Handoff Java:** Create the bucket with the right ACL/region up front (`POST /v1/storage/bucket/create`); set CORS for browser uploads (`POST /v1/storage/bucket/set_cors`).
- **Marketplace Schema Handoff Java:** Presigned URLs expire — set the shortest workable lifetime. Persistent objects bill by GB·month; set a TTL/lifecycle so unused blobs are reclaimed.