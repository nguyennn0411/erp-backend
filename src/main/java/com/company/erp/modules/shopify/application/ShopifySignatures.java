package com.company.erp.modules.shopify.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Shopify request authentication. Note the different encodings: the OAuth callback HMAC is HEX over the
 * sorted query string (without {@code hmac}); webhook HMAC is BASE64 over the raw request body.
 */
public final class ShopifySignatures {

    /** Anchored on both ends: an unanchored check can be bypassed (e.g. evil.com/x.myshopify.com). */
    private static final Pattern SHOP_DOMAIN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9\\-]*\\.myshopify\\.com$");

    private ShopifySignatures() {
    }

    public static boolean validShopDomain(String shop) {
        return shop != null && shop.length() <= 255 && SHOP_DOMAIN.matcher(shop).matches();
    }

    /** Normalises "my-shop", "my-shop.myshopify.com" or "https://my-shop.myshopify.com/" to the shop domain. */
    public static String normaliseShop(String input) {
        if (input == null) return null;
        String s = input.trim().toLowerCase().replaceFirst("^https?://", "").replaceAll("/.*$", "");
        if (!s.contains(".")) s = s + ".myshopify.com";
        return s;
    }

    public static boolean verifyCallback(Map<String, String> params, String secret) {
        String received = params.get("hmac");
        if (received == null || secret == null) return false;
        TreeMap<String, String> sorted = new TreeMap<>(params);
        sorted.remove("hmac");
        sorted.remove("signature");
        StringBuilder message = new StringBuilder();
        sorted.forEach((k, v) -> {
            if (message.length() > 0) message.append('&');
            message.append(k).append('=').append(v);
        });
        byte[] expected = hmac(secret, message.toString().getBytes(StandardCharsets.UTF_8));
        byte[] actual;
        try {
            actual = HexFormat.of().parseHex(received);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(expected, actual);
    }

    public static boolean verifyWebhook(byte[] rawBody, String headerHmac, String secret) {
        if (headerHmac == null || secret == null || rawBody == null) return false;
        byte[] actual;
        try {
            actual = Base64.getDecoder().decode(headerHmac.trim());
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(hmac(secret, rawBody), actual);
    }

    public static String webhookSignature(byte[] rawBody, String secret) {
        return Base64.getEncoder().encodeToString(hmac(secret, rawBody));
    }

    public static String callbackSignature(Map<String, String> paramsWithoutHmac, String secret) {
        TreeMap<String, String> sorted = new TreeMap<>(paramsWithoutHmac);
        StringBuilder message = new StringBuilder();
        sorted.forEach((k, v) -> {
            if (message.length() > 0) message.append('&');
            message.append(k).append('=').append(v);
        });
        return HexFormat.of().formatHex(hmac(secret, message.toString().getBytes(StandardCharsets.UTF_8)));
    }

    static byte[] hmac(String secret, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    public static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
