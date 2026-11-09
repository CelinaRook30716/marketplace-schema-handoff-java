package marketplace;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Regression checks for formatted envelopes and escaped JSON data. */
public final class InfraiHttpClientTest {
    public static void main(String[] args) throws Exception {
        Class<?> envelope = Class.forName("marketplace.InfraiHttpClient$Envelope");
        Method parse = envelope.getDeclaredMethod("parse", String.class);
        parse.setAccessible(true);
        Field ok = envelope.getDeclaredField("ok");
        Field data = envelope.getDeclaredField("data");
        ok.setAccessible(true);
        data.setAccessible(true);
        Object result = parse.invoke(null, "{\n \"ok\" : true, \"data\" : {\"default_value\" : true, \"url\" : \"https:\\/\\/example.com/a}b?x=\\\"yes\\\"\"}, \"error\": null }");
        if (!ok.getBoolean(result)) throw new AssertionError("Formatted success rejected");
        Method bool = InfraiHttpClient.class.getDeclaredMethod("booleanField", String.class, String.class);
        Method string = InfraiHttpClient.class.getDeclaredMethod("stringField", String.class, String.class);
        bool.setAccessible(true);
        string.setAccessible(true);
        if (!(Boolean) bool.invoke(null, data.get(result), "default_value")) throw new AssertionError("Formatted true lost");
        if ((Boolean) bool.invoke(null, "{\"nested\":{\"default_value\":true},\"default_value\" : false}", "default_value")) throw new AssertionError("Nested value leaked");
        if (!"https://example.com/a}b?x=\"yes\"".equals(string.invoke(null, data.get(result), "url"))) throw new AssertionError("Escaped string lost");
        Object rejected = parse.invoke(null, "{\"data\":{\"ok\":true},\"ok\" : false,\"error\":{\"message\":\"failed\"}}");
        if (ok.getBoolean(rejected)) throw new AssertionError("Nested ok overrides envelope");
        System.out.println("formatted JSON envelope, boolean and string checks passed");
    }
}
