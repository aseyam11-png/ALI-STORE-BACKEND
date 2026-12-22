# Supplier inventory sync network policy

The supplier inventory HTTP client fails closed unless the destination is explicitly configured.

## Required production configuration

Set `SUPPLIER_INVENTORY_ALLOWED_HOSTS` to a comma-separated list of exact supplier API hostnames, for example:

```text
SUPPLIER_INVENTORY_ALLOWED_HOSTS=inventory.vendor-one.example,api.vendor-two.example
```

Rules:

- Use hostnames only; do not include a scheme, port, wildcard, path, username, or token.
- The supplier `apiBaseUrl` must use HTTPS on the default port (443).
- The hostname must match one entry exactly after case and IDN normalization.
- Every resolved address must be public unicast; private, loopback, link-local, multicast, shared, and reserved ranges are rejected.
- HTTP redirects are not followed. A redirect response is treated as a failed sync.
- Responses are capped by `INVENTORY_SYNC_MAX_RESPONSE_BYTES` (default 10 MiB).

An empty allowlist intentionally disables outbound inventory requests. Configure the list through deployment environment variables; never put supplier credentials or tokens in this file or in Git.

DNS is checked before connecting, but the HTTP runtime performs its own hostname resolution. Production network egress rules should additionally restrict outbound traffic to the approved supplier destinations to mitigate DNS changes between validation and connection.
