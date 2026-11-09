package marketplace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Application layer: seller asset -> selected order schema -> buyer signed download. */
public final class MarketplaceHandoffService {
    private final InfraiHttpClient infrai;
    private final String bucket;
    private final String flagKey;

    public MarketplaceHandoffService(InfraiHttpClient infrai, String bucket, String flagKey) {
        this.infrai = infrai; this.bucket = bucket; this.flagKey = flagKey;
    }

    public Handoff handoff(SellerAsset asset, BuyerUpdate update, Order order) throws IOException, InterruptedException {
        boolean newSchema = infrai.defaultValue(flagKey);
        String key = newSchema ? "branches/order-schema-v2/" + order.id() + ".json" : "snapshots/order-schema-v1/" + order.id() + ".json";
        String operationId = "order-handoff-" + order.id() + "-" + (newSchema ? "v2" : "v1");
        if (newSchema) {
            String payload = v2(asset, update, order);
            infrai.putObject(bucket, key, Base64.getEncoder().encodeToString(payload.getBytes(StandardCharsets.UTF_8)), operationId);
        }
        String signedUrl = infrai.presignDownload(bucket, key, operationId);
        return new Handoff(order.id(), newSchema ? "branch-v2" : "snapshot-v1", key, signedUrl);
    }

    public void promote(String operationId) throws IOException, InterruptedException { infrai.rollout(flagKey, 100, operationId); }

    static String selectedKey(boolean newSchema, String orderId) {
        return newSchema ? "branches/order-schema-v2/" + orderId + ".json" : "snapshots/order-schema-v1/" + orderId + ".json";
    }
    private static String v2(SellerAsset asset, BuyerUpdate update, Order order) { return "{\"order_id\":\"" + order.id() + "\",\"asset_id\":\"" + asset.id() + "\",\"buyer_note\":\"" + update.note() + "\"}"; }

    public record SellerAsset(String id) {}
    public record BuyerUpdate(String note) {}
    public record Order(String id) {}
    public record Handoff(String orderId, String schema, String objectKey, String signedDownloadUrl) {}
}
