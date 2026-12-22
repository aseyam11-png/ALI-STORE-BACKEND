package com.store.inventory.service;

import com.store.common.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.IDN;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class SupplierInventoryEndpointPolicy {

    private final SupplierInventoryDnsResolver dnsResolver;

    private final String configuredAllowedHosts;

    public SupplierInventoryEndpointPolicy(
            SupplierInventoryDnsResolver dnsResolver,
            @Value("${app.inventory-sync.allowed-hosts:}") String configuredAllowedHosts) {
        this.dnsResolver = dnsResolver;
        this.configuredAllowedHosts = configuredAllowedHosts;
    }

    public URI validateBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new BusinessException("Supplier inventory API base URL is missing");
        }

        final URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("Supplier inventory API base URL is invalid");
        }

        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || host == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || isIpLiteral(host)) {
            throw new BusinessException(
                    "Supplier inventory API must use an allowlisted public HTTPS hostname on port 443");
        }

        String normalizedHost = normalizeHost(host);
        Set<String> allowedHosts = parseAllowedHosts();
        if (allowedHosts.isEmpty() || !allowedHosts.contains(normalizedHost)) {
            throw new BusinessException(
                    "Supplier inventory API hostname is not in SUPPLIER_INVENTORY_ALLOWED_HOSTS");
        }

        validatePublicDns(normalizedHost);
        return uri;
    }

    private Set<String> parseAllowedHosts() {
        if (configuredAllowedHosts == null || configuredAllowedHosts.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(configuredAllowedHosts.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .map(this::normalizeHost)
                .collect(Collectors.toUnmodifiableSet());
    }

    private String normalizeHost(String host) {
        try {
            String normalized = IDN.toASCII(host.trim()).toLowerCase(Locale.ROOT);
            while (normalized.endsWith(".")) {
                normalized = normalized.substring(0, normalized.length() - 1);
            }
            return normalized;
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("Supplier inventory API hostname is invalid");
        }
    }

    private boolean isIpLiteral(String host) {
        return host.contains(":") || host.matches("\\d{1,3}(?:\\.\\d{1,3}){3}");
    }

    private void validatePublicDns(String hostname) {
        final InetAddress[] addresses;
        try {
            addresses = dnsResolver.resolve(hostname);
        } catch (UnknownHostException ex) {
            throw new BusinessException("Supplier inventory API hostname could not be resolved");
        }

        if (addresses == null || addresses.length == 0) {
            throw new BusinessException("Supplier inventory API hostname has no DNS addresses");
        }

        for (InetAddress address : addresses) {
            if (isNonPublicAddress(address)) {
                throw new BusinessException(
                        "Supplier inventory API hostname resolves to a private or reserved network address");
            }
        }
    }

    private boolean isNonPublicAddress(InetAddress address) {
        if (address == null
                || address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address && bytes.length == 4) {
            return isNonPublicIpv4(bytes);
        }

        if (address instanceof Inet6Address && bytes.length == 16) {
            int first = bytes[0] & 0xff;
            boolean ipv4Mapped = true;
            for (int index = 0; index < 10; index++) {
                ipv4Mapped &= bytes[index] == 0;
            }
            ipv4Mapped &= (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff;
            if (ipv4Mapped) {
                return isNonPublicIpv4(Arrays.copyOfRange(bytes, 12, 16));
            }

            if ((first & 0xe0) != 0x20) {
                // Permit only IPv6 global-unicast space (2000::/3).
                // This excludes NAT64, unique-local, link-local, multicast,
                // IPv4-compatible, and other non-global translation ranges.
                return true;
            }

            int second = bytes[1] & 0xff;
            int third = bytes[2] & 0xff;
            boolean specialPurpose2001 =
                    first == 0x20 && second == 0x01 && third <= 0x01;
            boolean documentation = first == 0x20 && second == 0x01
                    && third == 0x0d && (bytes[3] & 0xff) == 0xb8;
            boolean sixToFour = first == 0x20 && second == 0x02;
            boolean ipv6Documentation = first == 0x3f
                    && second == 0xff && (third & 0xf0) == 0x00;
            boolean segmentRouting = first == 0x5f && second == 0x00;

            return specialPurpose2001
                    || documentation
                    || sixToFour
                    || ipv6Documentation
                    || segmentRouting;
        }

        return false;
    }

    private boolean isNonPublicIpv4(byte[] bytes) {
        int a = bytes[0] & 0xff;
        int b = bytes[1] & 0xff;
        int c = bytes[2] & 0xff;

        return a == 0
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 192 && b == 0)
                || (a == 192 && b == 88 && c == 99)
                || (a == 198 && (b == 18 || b == 19))
                || (a == 198 && b == 51 && c == 100)
                || (a == 203 && b == 0 && c == 113)
                || a >= 224;
    }
}
