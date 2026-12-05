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
                });
        setAllowedHosts(policy, "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example"));
    }

    @Test
    void failsClosedWhenDnsCannotResolveTheAllowlistedHost() {
        SupplierInventoryEndpointPolicy policy = new SupplierInventoryEndpointPolicy(
                new SupplierInventoryDnsResolver() {
                    @Override
                    public InetAddress[] resolve(String hostname) throws UnknownHostException {
                        throw new UnknownHostException(hostname);
                    }
                });
        setAllowedHosts(policy, "api.partner.example");

        assertThrows(
                BusinessException.class,
                () -> policy.validateBaseUrl("https://api.partner.example"));
    }

    private static SupplierInventoryEndpointPolicy policy(
            String allowedHosts,
            InetAddress result) {
        SupplierInventoryEndpointPolicy policy = new SupplierInventoryEndpointPolicy(
                hostname -> new InetAddress[] { result });
        setAllowedHosts(policy, allowedHosts);
        return policy;
    }

    private static void setAllowedHosts(
            SupplierInventoryEndpointPolicy policy,
            String allowedHosts) {
        try {
            var field = SupplierInventoryEndpointPolicy.class.getDeclaredField("configuredAllowedHosts");
            field.setAccessible(true);
            field.set(policy, allowedHosts);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static InetAddress address(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException(ex);
        }
    }
}
