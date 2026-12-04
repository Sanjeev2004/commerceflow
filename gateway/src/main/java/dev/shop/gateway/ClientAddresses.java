package dev.shop.gateway;

/**
 * Chooses the address stored in a rate-limit key.
 * Forwarded headers are ignored unless the process is explicitly behind a proxy that sets them.
 * A client that can reach the gateway directly must not be able to pick its own bucket.
 */
public final class ClientAddresses {
    private ClientAddresses() {}

    public static String rateLimitIdentity(String remoteAddress, String forwardedFor, boolean trustForwarded) {
        if (trustForwarded) {
            String forwarded = firstForwardedAddress(forwardedFor);
            if (forwarded != null) return forwarded;
        }
        if (remoteAddress == null || remoteAddress.isBlank()) return "unknown";
        return remoteAddress;
    }

    static String firstForwardedAddress(String header) {
        if (header == null || header.isBlank()) return null;
        String first = header.split(",", 2)[0].trim();
        if (first.length() >= 2 && first.charAt(0) == '"' && first.charAt(first.length() - 1) == '"') {
            first = first.substring(1, first.length() - 1).trim();
        }
        if (first.startsWith("[") && first.contains("]")) {
            first = first.substring(1, first.indexOf(']'));
        } else if (first.chars().filter(ch -> ch == ':').count() == 1) {
            first = first.substring(0, first.indexOf(':'));
        }
        if (first.isBlank() || first.length() > 64 || !first.matches("[0-9A-Fa-f:.]+")) return null;
        return first;
    }
}
