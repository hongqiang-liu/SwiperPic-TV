# Protocol fixtures

All files in this directory are public deterministic test data. Secrets under `vectors/` are test keys only and must never be reused by an application.

- `valid/`: payloads that both Dart and Kotlin must parse.
- `forward-compatible/`: valid payloads containing unknown fields that readers must ignore.
- `invalid/`: payloads that must be rejected with the error named in `manifest.json`.
- `vectors/`: byte-exact SHA-256 and HMAC-SHA256 known-answer tests.

JSON body hashes are calculated over the exact UTF-8 bytes in the vector, without newline normalization. The canonical request path uses RFC 3986 query encoding and query pairs sorted first by encoded key and then by encoded value. Header names are not part of the canonical string; their values are joined with LF (`0A`) in the order documented by protocol v1.
