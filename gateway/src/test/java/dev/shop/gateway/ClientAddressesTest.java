package dev.shop.gateway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientAddressesTest {
    @Test
    void ignoresForwardedHeaderUnlessTheProxyIsTrusted() {
        assertEquals("10.0.0.8", ClientAddresses.rateLimitIdentity("10.0.0.8", "203.0.113.9", false));
    }

    @Test
    void usesTheFirstForwardedAddressWhenTheProxyIsTrusted() {
        assertEquals("203.0.113.9", ClientAddresses.rateLimitIdentity("10.0.0.8", "203.0.113.9, 10.0.0.8", true));
    }

    @Test
    void stripsAnIpv4PortAndKeepsIpv6() {
        assertEquals("203.0.113.9", ClientAddresses.firstForwardedAddress("203.0.113.9:54421"));
        assertEquals("2001:db8::1", ClientAddresses.firstForwardedAddress("[2001:db8::1]:443"));
    }

    @Test
    void rejectsAForwardedValueThatIsNotAnAddress() {
        assertEquals("10.0.0.8", ClientAddresses.rateLimitIdentity("10.0.0.8", "not a host", true));
        assertEquals("unknown", ClientAddresses.rateLimitIdentity("  ", null, false));
    }
}
