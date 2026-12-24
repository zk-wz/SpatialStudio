# Local HTTPS package host

- Serve local App Center packages from a separate process, port and data directory from the catalog and direct link service.
- Provide read-only access to complete per-app dependency `tar.gz` files under release subdirectories. Support Range. Do not expose directory listings, credentials, release private keys or other paths.
- Store the TLS private key only in the configured Git-ignored `.secrets` directory. The certificate SAN must match the configured download host. Trust it only for that exact domain in Debug. Never disable TLS verification.
- Leave installation and review to their respective components. Integrate remote file hosting separately only on explicit user instructions.
- Warn if the package directory is absent or empty but keep the service ready. Detect newly added complete `tar.gz` files on request and cache their actual digests. Do not scan all package contents at startup. Check incoming packages before publishing by atomic rename. Return 404 for missing or deleted packages. Never expose staged files or symlinks.
