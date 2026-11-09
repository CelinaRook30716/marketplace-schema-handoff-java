package marketplace;

/** Focused business test with no network dependency. */
public final class MarketplaceHandoffServiceTest {
    public static void main(String[] args) {
        String orderId = "order-1842";
        String previous = MarketplaceHandoffService.selectedKey(false, orderId);
        String candidate = MarketplaceHandoffService.selectedKey(true, orderId);
        if (!"snapshots/order-schema-v1/order-1842.json".equals(previous)) throw new AssertionError(previous);
        if (!"branches/order-schema-v2/order-1842.json".equals(candidate)) throw new AssertionError(candidate);
        System.out.println("schema decision selects the snapshot before promotion and the branch after promotion");
    }
}
