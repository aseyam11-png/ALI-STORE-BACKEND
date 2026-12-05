package com.store.inventory.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.store.common.exception.BusinessException;
import com.store.inventory.dto.SupplierInventoryResponse;
import com.store.supplier.entity.Supplier;
import com.store.supplier.service.SupplierCredentialResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;

@Component
@RequiredArgsConstructor
public class HttpSupplierInventoryClient implements SupplierInventoryClient {

    private final Environment environment;
    private final SupplierCredentialResolver credentialResolver;
    private final SupplierInventoryEndpointPolicy endpointPolicy;
    private final ObjectMapper objectMapper;

    @Value("${app.inventory-sync.max-response-bytes:10485760}")
    private int maxResponseBytes;

    @Override
    public SupplierInventoryResponse fetchInventory(Supplier supplier) {
        if (!Boolean.TRUE.equals(supplier.getInventorySyncEnabled())) {
            throw new IllegalStateException("Supplier inventory sync is disabled");
        }
        if (supplier.getApiBaseUrl() == null || supplier.getApiBaseUrl().isBlank()) {
            throw new IllegalStateException(
                    "Supplier inventory API is not configured for supplier "
                            + supplier.getExternalCode());
        }
        if (maxResponseBytes < 1) {
            throw new IllegalStateException("Supplier inventory response size limit must be positive");
        }

        URI baseUri = endpointPolicy.validateBaseUrl(supplier.getApiBaseUrl());
        String apiPath = environment.getProperty(
                "app.inventory-sync.api-path", "/v1/inventory");
        URI endpoint = buildEndpoint(baseUri, apiPath);

        String apiToken = credentialResolver.resolveApiToken(supplier);
        if (apiToken.isBlank()) {
            throw new IllegalStateException(
                    "No supplier API token is configured for "
                            + supplier.getExternalCode());
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(
                    HttpURLConnection connection,
                    HttpMethod httpMethod) throws IOException {
                super.prepareConnection(connection, httpMethod);
                // Never forward the supplier bearer token through an unvalidated redirect.
                connection.setInstanceFollowRedirects(false);
            }
        };
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);

        try {
            SupplierInventoryResponse response = RestClient.builder()
                    .requestFactory(factory)
                    .build()
                    .get()
                    .uri(endpoint)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiToken)
                    .exchange((request, clientResponse) -> {
                        if (!clientResponse.getStatusCode().is2xxSuccessful()) {
                            throw new IllegalStateException(
                                    "Supplier inventory endpoint returned a non-success status");
                        }

                        MediaType contentType = clientResponse.getHeaders().getContentType();
                        if (contentType != null
                                && !MediaType.APPLICATION_JSON.isCompatibleWith(contentType)) {
                            throw new IllegalStateException(
                                    "Supplier inventory endpoint did not return JSON");
                        }

                        long contentLength = clientResponse.getHeaders().getContentLength();
                        if (contentLength > maxResponseBytes) {
                            throw new IllegalStateException(
                                    "Supplier inventory response exceeds the configured size limit");
                        }

                        byte[] body = readBounded(clientResponse.getBody(), maxResponseBytes);
                        return objectMapper.readValue(body, SupplierInventoryResponse.class);
                    });

            if (response == null || response.getItems() == null) {
                throw new IllegalStateException(
                        "Supplier returned an invalid inventory response");
            }
            return response;
        } catch (RestClientException ex) {
            throw new IllegalStateException(
                    "Supplier inventory request failed", ex);
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Supplier inventory response could not be decoded", ex);
        }
    }

    private URI buildEndpoint(URI baseUri, String apiPath) {
        if (apiPath == null
                || !apiPath.startsWith("/")
                || apiPath.startsWith("//")
                || apiPath.contains("://")
                || apiPath.contains("?")
                || apiPath.contains("#")) {
            throw new BusinessException("Supplier inventory API path configuration is invalid");
        }

        String endpoint = baseUri.toString().replaceAll("/+$", "") + apiPath;
        URI endpointUri = URI.create(endpoint);

        if (!baseUri.getScheme().equalsIgnoreCase(endpointUri.getScheme())
                || !baseUri.getHost().equalsIgnoreCase(endpointUri.getHost())
                || baseUri.getPort() != endpointUri.getPort()) {
            throw new BusinessException("Supplier inventory API path changed the trusted destination");
        }
        return endpointUri;
    }

    private byte[] readBounded(InputStream input, int maxBytes) throws IOException {
        try (InputStream source = input;
             ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(maxBytes, 64 * 1024))) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = source.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IllegalStateException(
                            "Supplier inventory response exceeds the configured size limit");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }
}
