package marketplace;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.ArrayList;

/** Small REST boundary shared by storage and release decisions. */
public final class InfraiHttpClient {
    private static final String BASE_URL = "https://api.infrai.cc";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String apiKey;

    public InfraiHttpClient() {
        apiKey = System.getenv("INFRAI_API_KEY");
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("INFRAI_API_KEY is required");
    }

    public void createBucket(String bucket, String operationId) throws IOException, InterruptedException {
        call("POST", "/v1/storage/bucket/create", "{\"name\":\"" + json(bucket) + "\"}", operationId);
    }

    public void putObject(String bucket, String key, String dataBase64, String operationId)
            throws IOException, InterruptedException {
        call("PUT", "/v1/storage/object/put/" + segment(bucket) + "/" + segment(key),
                "{\"data_base64\":\"" + json(dataBase64) + "\"}", operationId);
    }

    public String presignDownload(String bucket, String key, String operationId) throws IOException, InterruptedException {
        String data = call("POST", "/v1/storage/object/presign/" + segment(bucket) + "/" + segment(key),
                "{\"op\":\"get\",\"expires_seconds\":300,\"idempotency_key\":\"" + json(operationId) + "\"}", operationId);
        return stringField(data, "url");
    }

    public boolean defaultValue(String flagKey) throws IOException, InterruptedException {
        String data = call("GET", "/v1/flags/get/" + segment(flagKey), null, null);
        return booleanField(data, "default_value");
    }

    public void createSchemaFlag(String flagKey, String operationId) throws IOException, InterruptedException {
        call("POST", "/v1/flags/set",
                "{\"key\":\"" + json(flagKey)
                        + "\",\"description\":\"Marketplace order schema v2 handoff demo\",\"type\":\"bool\",\"default_value\":true}", operationId);
    }

    public void rollout(String flagKey, int percentage, String operationId) throws IOException, InterruptedException {
        call("POST", "/v1/flags/rollout/" + segment(flagKey),
                "{\"key\":\"" + json(flagKey) + "\",\"percentage\":" + percentage
                        + ",\"salt\":\"" + json(flagKey) + "\",\"sticky_unit\":\"user_id\",\"version\":1}", operationId);
    }

    private String call(String method, String path, String body, String operationId) throws IOException, InterruptedException {
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(BASE_URL + path))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json");
            if (operationId != null) request.header("Idempotency-Key", operationId);
            if (body != null) request.header("Content-Type", "application/json");
            request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            Envelope envelope = Envelope.parse(response.body());
            if (response.statusCode() == 429 && attempt < 3) {
                Thread.sleep(retryAfter(response, attempt));
                continue;
            }
            if (!envelope.ok) throw new InfraiRejectedException(response.statusCode(), envelope.error);
            if (response.statusCode() >= 500) throw new IOException("Transport status " + response.statusCode());
            return envelope.data;
        }
        throw new IOException("Request retry limit reached");
    }

    private static long retryAfter(HttpResponse<?> response, int attempt) {
        return response.headers().firstValue("Retry-After").map(value -> {
            try { return Long.parseLong(value.trim()) * 1000L; }
            catch (NumberFormatException ignored) { return 250L * (1L << attempt); }
        }).orElse(250L * (1L << attempt));
    }

    private static String segment(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static String json(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\""); }
    private static String stringField(String json, String field) {
        Object value = Json.object(json).get(field);
        if (!(value instanceof String)) throw new IllegalArgumentException("Missing string " + field);
        return (String) value;
    }
    private static boolean booleanField(String json, String field) {
        Object value = Json.object(json).get(field);
        if (!(value instanceof Boolean)) throw new IllegalArgumentException("Missing boolean " + field);
        return (Boolean) value;
    }

    private static final class Envelope {
        final boolean ok; final String data; final String error;
        Envelope(boolean ok, String data, String error) { this.ok = ok; this.data = data; this.error = error; }
        static Envelope parse(String json) {
            Map<String, Object> fields = Json.object(json);
            Object ok = fields.get("ok");
            if (!(ok instanceof Boolean)) throw new IllegalArgumentException("API envelope lacks ok");
            return new Envelope((Boolean) ok, Json.member(json, "data"), Json.member(json, "error"));
        }
    }

    /** JSON reader: field lookup is scoped to its object, independent of formatting. */
    private static final class Json {
        final String source;
        int pos;
        Json(String source) { this.source = source; }
        static Map<String, Object> object(String source) {
            Json reader = new Json(source);
            Object value = reader.value();
            reader.space();
            if (reader.pos != source.length() || !(value instanceof Map)) throw reader.invalid();
            @SuppressWarnings("unchecked") Map<String, Object> result = (Map<String, Object>) value;
            return result;
        }
        static String member(String source, String name) {
            Json reader = new Json(source);
            reader.take('{');
            if (reader.peek('}')) return "{}";
            do {
                String key = reader.string();
                reader.take(':');
                reader.space();
                int start = reader.pos;
                reader.value();
                if (name.equals(key)) return source.substring(start, reader.pos);
            } while (reader.peek(','));
            return "{}";
        }
        Object value() {
            space();
            if (pos >= source.length()) throw invalid();
            char c = source.charAt(pos);
            if (c == '"') return string();
            if (peek('{')) {
                Map<String, Object> result = new LinkedHashMap<>();
                if (peek('}')) return result;
                do { String key = string(); take(':'); result.put(key, value()); } while (peek(','));
                take('}'); return result;
            }
            if (peek('[')) {
                ArrayList<Object> result = new ArrayList<>();
                if (peek(']')) return result;
                do { result.add(value()); } while (peek(','));
                take(']'); return result;
            }
            for (String literal : new String[]{"true", "false", "null"}) {
                if (source.startsWith(literal, pos)) {
                    pos += literal.length();
                    return literal.equals("null") ? null : Boolean.valueOf(literal);
                }
            }
            java.util.regex.Matcher number = java.util.regex.Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?").matcher(source);
            number.region(pos, source.length());
            if (!number.lookingAt()) throw invalid();
            pos = number.end(); return new java.math.BigDecimal(number.group());
        }
        String string() {
            take('"');
            StringBuilder result = new StringBuilder();
            while (pos < source.length()) {
                char c = source.charAt(pos++);
                if (c == '"') return result.toString();
                if (c < 32) throw invalid();
                if (c == '\\') {
                    if (pos >= source.length()) throw invalid();
                    c = source.charAt(pos++);
                    switch (c) {
                        case '"': case '\\': case '/': break;
                        case 'b': c = '\b'; break;
                        case 'f': c = '\f'; break;
                        case 'n': c = '\n'; break;
                        case 'r': c = '\r'; break;
                        case 't': c = '\t'; break;
                        case 'u':
                            if (pos + 4 > source.length()) throw invalid();
                            try { c = (char) Integer.parseInt(source.substring(pos, pos + 4), 16); }
                            catch (NumberFormatException e) { throw invalid(); }
                            pos += 4; break;
                        default: throw invalid();
                    }
                }
                result.append(c);
            }
            throw invalid();
        }
        void space() { while (pos < source.length() && " \t\r\n".indexOf(source.charAt(pos)) >= 0) pos++; }
        boolean peek(char c) { space(); if (pos < source.length() && source.charAt(pos) == c) { pos++; return true; } return false; }
        void take(char c) { if (!peek(c)) throw invalid(); }
        IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid JSON response at " + pos); }
    }

    public static final class InfraiRejectedException extends IOException {
        public InfraiRejectedException(int status, String error) { super("API rejected request with status " + status + ": " + error); }
    }
}
