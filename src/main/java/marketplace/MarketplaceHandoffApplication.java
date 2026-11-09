package marketplace;

/** Executable adapter; a Spring controller would bind the three records at this boundary. */
public final class MarketplaceHandoffApplication {
    public static void main(String[] args) throws Exception {
        String bucket = "marketplace-handoff-" + Long.toString(System.currentTimeMillis(), 36);
        InfraiHttpClient infrai = new InfraiHttpClient();
        infrai.createBucket(bucket, "bucket-" + bucket);
        String flagKey = bucket + "-order-schema-v2";
        System.out.println("bucket=" + bucket + " flag=" + flagKey);
        infrai.createSchemaFlag(flagKey, "flag-" + flagKey);
        MarketplaceHandoffService service = new MarketplaceHandoffService(infrai, bucket, flagKey);
        service.promote("promote-" + flagKey);
        MarketplaceHandoffService.Handoff handoff = service.handoff(
                new MarketplaceHandoffService.SellerAsset("seller-asset-73"),
                new MarketplaceHandoffService.BuyerUpdate("release after address review"),
                new MarketplaceHandoffService.Order("order-1842"));
        System.out.println("order=" + handoff.orderId() + " schema=" + handoff.schema() + " download=" + handoff.signedDownloadUrl());
    }
}
