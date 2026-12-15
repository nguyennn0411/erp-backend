package com.company.erp.modules.shopify.application;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal Shopify HTTP client: OAuth token endpoint and the GraphQL Admin API with throttling (query cost
 * bucket), 429 and 5xx retry/backoff. Access tokens are never logged.
 */
@Component
public class ShopifyClient {

    private static final Logger log = LoggerFactory.getLogger(ShopifyClient.class);
    static final int MAX_ATTEMPTS = 5;

    /** Pause abstraction so tests do not wait for real backoff. */
    public interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    public record TokenResponse(String accessToken, String scope, Long expiresIn, String refreshToken, Long refreshTokenExpiresIn) {
    }

    /** {@code code}: AUTH (token invalid/revoked), INVALID_REFRESH, THROTTLED, HTTP, GRAPHQL, ACCESS_DENIED (missing scope), NETWORK. */
    public static class ShopifyApiException extends RuntimeException {
        private final String code;
        private final boolean retryable;

        public ShopifyApiException(String code, boolean retryable, String message) {
            super(message);
            this.code = code;
            this.retryable = retryable;
        }

        public String code() {
            return code;
        }

        public boolean retryable() {
            return retryable;
        }
    }

    private final ShopifyProperties properties;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile Sleeper sleeper = d -> Thread.sleep(d.toMillis());

    public ShopifyClient(ShopifyProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
    }

    public void setSleeper(Sleeper sleeper) {
        this.sleeper = sleeper;
    }

    // ---------------------------------------------------------------- OAuth

    public TokenResponse exchangeCode(String shop, String code) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", properties.clientId());
        form.put("client_secret", properties.clientSecret());
        form.put("code", code);
        form.put("expiring", "1"); // expiring offline token + refresh token (required for new apps)
        return token(shop, form);
    }

    public TokenResponse refresh(String shop, String refreshToken) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", properties.clientId());
        form.put("client_secret", properties.clientSecret());
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        return token(shop, form);
    }

    private TokenResponse token(String shop, Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(properties.baseUrl(shop) + "/admin/oauth/access_token"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        for (int attempt = 1; ; attempt++) {
            HttpResponse<String> res;
            try {
                res = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                if (attempt >= 3) throw new ShopifyApiException("NETWORK", true, "Token endpoint unreachable");
                pause(Duration.ofSeconds(attempt));
                continue;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ShopifyApiException("NETWORK", true, "Interrupted");
            }
            int s = res.statusCode();
            if (s == 200) {
                JsonNode n = json.readTree(res.body());
                return new TokenResponse(text(n, "access_token"), text(n, "scope"), longOrNull(n, "expires_in"),
                        text(n, "refresh_token"), longOrNull(n, "refresh_token_expires_in"));
            }
            if ((s == 429 || s >= 500) && attempt < 3) {
                pause(Duration.ofSeconds(attempt));
                continue;
            }
            // 400/401 invalid_request etc. — do not retry blindly
            throw new ShopifyApiException(form.containsKey("grant_type") ? "INVALID_REFRESH" : "AUTH", false,
                    "Token request rejected with HTTP " + s);
        }
    }

    // ---------------------------------------------------------------- GraphQL Admin API

    /** Executes a query and returns {@code data}. Retries throttling, 429 and 5xx with backoff. */
    public JsonNode graphql(String shop, String accessToken, String query, Map<String, Object> variables) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", query);
        payload.put("variables", variables == null ? Map.of() : variables);
        HttpRequest request = HttpRequest.newBuilder(URI.create(properties.baseUrl(shop) + "/admin/api/" + properties.apiVersion()
                        + "/graphql.json"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json").header("X-Shopify-Access-Token", accessToken)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
        for (int attempt = 1; ; attempt++) {
            HttpResponse<String> res;
            try {
                res = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                if (attempt >= MAX_ATTEMPTS) throw new ShopifyApiException("NETWORK", true, "Shopify unreachable");
                pause(backoff(attempt));
                continue;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ShopifyApiException("NETWORK", true, "Interrupted");
            }
            int s = res.statusCode();
            if (s == 401 || s == 403) {
                throw new ShopifyApiException("AUTH", false, "Shopify rejected the access token (HTTP " + s + ")");
            }
            if (s == 429 || s >= 500) {
                if (attempt >= MAX_ATTEMPTS) throw new ShopifyApiException(s == 429 ? "THROTTLED" : "HTTP", true, "Shopify HTTP " + s);
                pause(s == 429 ? retryAfter(res) : backoff(attempt));
                continue;
            }
            if (s != 200) {
                throw new ShopifyApiException("HTTP", false, "Shopify HTTP " + s);
            }
            JsonNode body = json.readTree(res.body());
            JsonNode errors = body.get("errors");
            if (errors != null && !errors.isEmpty()) {
                boolean throttled = false;
                for (JsonNode e : errors) {
                    JsonNode code = e.path("extensions").path("code");
                    if ("THROTTLED".equals(code.asString(""))) throttled = true;
                }
                if (throttled) {
                    if (attempt >= MAX_ATTEMPTS) throw new ShopifyApiException("THROTTLED", true, "GraphQL throttled");
                    Duration wait = throttleWait(body.path("extensions").path("cost"));
                    log.debug("Shopify GraphQL throttled for {}, waiting {}", shop, wait);
                    pause(wait);
                    continue;
                }
                if (onlyProtectedDataDenied(errors) && body.path("data").isObject()) {
                    // the app is not approved for some protected customer data: those fields are null, the rest is usable
                    log.warn("Shopify {}: protected customer data not granted ({} field error(s)); continuing without it", shop, errors.size());
                    return body.path("data");
                }
                if (anyAccessDenied(errors)) {
                    throw new ShopifyApiException("ACCESS_DENIED", false, "Shopify denied access (missing app permission): "
                            + errors.get(0).path("message").asString("access denied"));
                }
                throw new ShopifyApiException("GRAPHQL", false, "GraphQL error: " + errors.get(0).path("message").asString("unknown"));
            }
            return body.path("data");
        }
    }

    private static final java.util.Set<String> PROTECTED_FIELDS = java.util.Set.of("shippingAddress", "customer", "email", "phone",
            "firstName", "lastName", "defaultEmailAddress", "defaultPhoneNumber", "name");

    /** Every error points into a protected customer data field (null in the response). */
    static boolean onlyProtectedDataDenied(JsonNode errors) {
        for (JsonNode e : errors) {
            boolean protectedPath = false;
            for (JsonNode p : e.path("path")) {
                if (p.isString() && PROTECTED_FIELDS.contains(p.asString())) protectedPath = true;
            }
            if (!protectedPath) return false;
        }
        return true;
    }

    static boolean anyAccessDenied(JsonNode errors) {
        for (JsonNode e : errors) {
            if ("ACCESS_DENIED".equals(e.path("extensions").path("code").asString(""))) return true;
        }
        return false;
    }

    /** Best effort: revokes the app's access for the shop (uninstalls the app). */
    public boolean revoke(String shop, String accessToken) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(properties.baseUrl(shop) + "/admin/api_permissions/current.json"))
                .timeout(Duration.ofSeconds(20)).header("X-Shopify-Access-Token", accessToken).DELETE().build();
        try {
            int s = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return s >= 200 && s < 300;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Seconds needed for the bucket to refill the requested cost (minimum 1s, as recommended by Shopify). */
    static Duration throttleWait(JsonNode cost) {
        double requested = cost.path("requestedQueryCost").asDouble(0);
        JsonNode status = cost.path("throttleStatus");
        double available = status.path("currentlyAvailable").asDouble(0);
        double restore = status.path("restoreRate").asDouble(50);
        double seconds = restore <= 0 ? 1 : Math.ceil(Math.max(0, requested - available) / restore);
        return Duration.ofSeconds((long) Math.min(60, Math.max(1, seconds)));
    }

    private static Duration backoff(int attempt) {
        return Duration.ofSeconds(Math.min(30, 1L << (attempt - 1)));
    }

    private static Duration retryAfter(HttpResponse<?> res) {
        try {
            return Duration.ofSeconds(Math.max(1, Math.min(60, Long.parseLong(res.headers().firstValue("Retry-After").orElse("2")))));
        } catch (NumberFormatException e) {
            return Duration.ofSeconds(2);
        }
    }

    private void pause(Duration d) {
        try {
            sleeper.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ShopifyApiException("NETWORK", true, "Interrupted");
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static Long longOrNull(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asLong();
    }
}
