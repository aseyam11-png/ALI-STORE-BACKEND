package com.store.inventory.service;

import com.store.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SupplierInventoryEndpointPolicyTest {

    private static final InetAddress PUBLIC_ADDRESS = address("93.184.216.34");

    @Test
    void acceptsOnlyAnAllowlistedPublicHttpsHost() {
        SupplierInventoryEndpointPolicy policy = policy("api.partner.example", PUBLIC_ADDRESS);

        var uri = policy.validateBaseUrl("https://api.partner.example");

        assertEquals("https", uri.getScheme());
        assertEquals("api.partner.example", uri.getHost());
    }

    @Test
    void failsClosedWhenNoHostAllowlistIsConfigured() {
        SupplierInventoryEndpointPolicy policy = policy("", PUBLIC_ADDRESS);

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example"));
    }

    @Test
    void rejectsHostsOutsideTheConfiguredAllowlist() {
        SupplierInventoryEndpointPolicy policy = policy("api.partner.example", PUBLIC_ADDRESS);

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://other.partner.example"));
    }

    @Test
    void rejectsNonHttpsSchemesAndNonDefaultPorts() {
        SupplierInventoryEndpointPolicy policy = policy("api.partner.example", PUBLIC_ADDRESS);

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("http://api.partner.example"));
        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example:8443"));
    }

    @Test
    void rejectsUserInfoQueryAndFragmentComponents() {
        SupplierInventoryEndpointPolicy policy = policy("api.partner.example", PUBLIC_ADDRESS);

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://user:secret@api.partner.example"));
        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example?target=internal"));
        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example#fragment"));
    }

    @Test
    void rejectsIpLiteralsAndLoopbackHosts() {
        SupplierInventoryEndpointPolicy policy = policy("api.partner.example,127.0.0.1", PUBLIC_ADDRESS);

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://127.0.0.1"));
        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://localhost"));
    }

    @Test
    void rejectsDnsResultsThatContainAnyPrivateOrReservedAddress() {
        SupplierInventoryEndpointPolicy policy = new SupplierInventoryEndpointPolicy(
                new SupplierInventoryDnsResolver() {
                    @Override
                    public InetAddress[] resolve(String hostname) {
                        return new InetAddress[] { PUBLIC_ADDRESS, address("127.0.0.1") };
                    }
                },
                "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example"));
    }

    @Test
    void rejectsUniqueLocalAndIpv4MappedPrivateIpv6DnsResults() {
        SupplierInventoryEndpointPolicy policy = new SupplierInventoryEndpointPolicy(
                new SupplierInventoryDnsResolver() {
                    @Override
                    public InetAddress[] resolve(String hostname) {
                        byte[] mappedLoopback = new byte[16];
                        mappedLoopback[10] = (byte) 0xff;
                        mappedLoopback[11] = (byte) 0xff;
                        mappedLoopback[12] = 127;
                        mappedLoopback[15] = 1;
                        try {
                            return new InetAddress[] {
                                    address("fc00::1"),
                                    InetAddress.getByAddress(mappedLoopback)
                            };
                        } catch (UnknownHostException ex) {
                            throw new IllegalArgumentException(ex);
                        }
                    }
                },
                "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example"));
    }

    @Test
    void rejectsGloballyAddressedButNonGloballyReachableIpv6Ranges() {
        SupplierInventoryEndpointPolicy documentationPolicy = new SupplierInventoryEndpointPolicy(
                resolverFor("3fff::1"),
                "api.partner.example");
        SupplierInventoryEndpointPolicy segmentRoutingPolicy = new SupplierInventoryEndpointPolicy(
                resolverFor("5f00::1"),
                "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> documentationPolicy.validateBaseUrl("https://api.partner.example"));
        assertThrows(
                BusinessException.class,
                () -> segmentRoutingPolicy.validateBaseUrl("https://api.partner.example"));
    }

    @Test
    void rejectsNat64AndSixToFourIpv6Destinations() {
        SupplierInventoryEndpointPolicy nat64Policy = new SupplierInventoryEndpointPolicy(
                resolverFor("64:ff9b::a00:1"),
                "api.partner.example");
        SupplierInventoryEndpointPolicy sixToFourPolicy = new SupplierInventoryEndpointPolicy(
                resolverFor("2002:0a00:0001::1"),
                "api.partner.example");
        SupplierInventoryEndpointPolicy specialPurposePolicy = new SupplierInventoryEndpointPolicy(
                resolverFor("2001:0000::1"),
                "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> nat64Policy.validateBaseUrl("https://api.partner.example"));
        assertThrows(
                BusinessException.class,
                () -> sixToFourPolicy.validateBaseUrl("https://api.partner.example"));
        assertThrows(
                BusinessException.class,
                () -> specialPurposePolicy.validateBaseUrl("https://api.partner.example"));
    }

    @Test
    void failsClosedWhenDnsCannotResolveTheAllowlistedHost() {
        SupplierInventoryEndpointPolicy policy = new SupplierInventoryEndpointPolicy(
                new SupplierInventoryDnsResolver() {
                    @Override
                    public InetAddress[] resolve(String hostname) throws UnknownHostException {
                        throw new UnknownHostException(hostname);
                    }
                },
                "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example"));
    }

    private static SupplierInventoryEndpointPolicy policy(
            String allowedHosts,
            InetAddress result) {
        return new SupplierInventoryEndpointPolicy(
                new SupplierInventoryDnsResolver() {
                    @Override
                    public InetAddress[] resolve(String hostname) {
                        return new InetAddress[] { result };
                    }
                },
                allowedHosts);
    }

    private static SupplierInventoryDnsResolver resolverFor(String ipAddress) {
        return new SupplierInventoryDnsResolver() {
            @Override
            public InetAddress[] resolve(String hostname) {
                return new InetAddress[] { address(ipAddress) };
            }
        };
    }

    private static InetAddress address(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException(ex);
        }
    }
}
