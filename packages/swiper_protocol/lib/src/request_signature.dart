import 'dart:convert';

import 'package:crypto/crypto.dart';

abstract final class RequestSignature {
  static String sha256Hex(List<int> bytes) => sha256.convert(bytes).toString();

  static String canonicalPath(String pathWithQuery) {
    final uri = Uri.parse(pathWithQuery);
    if (uri.query.isEmpty) {
      return uri.path;
    }

    final pairs = <(String, String)>[];
    for (final entry in uri.queryParametersAll.entries) {
      for (final value in entry.value) {
        pairs.add((entry.key, value));
      }
    }
    pairs.sort((left, right) {
      final keyOrder = left.$1.compareTo(right.$1);
      return keyOrder != 0 ? keyOrder : left.$2.compareTo(right.$2);
    });

    final query = pairs
        .map(
          (pair) =>
              '${Uri.encodeQueryComponent(pair.$1)}='
              '${Uri.encodeQueryComponent(pair.$2)}',
        )
        .join('&');
    return '${uri.path}?$query';
  }

  static String canonicalString({
    required String method,
    required String pathWithQuery,
    required String keyId,
    required int counter,
    required String nonce,
    required String contentSha256,
  }) => [
    method.toUpperCase(),
    canonicalPath(pathWithQuery),
    keyId,
    counter.toString(),
    nonce,
    contentSha256,
  ].join('\n');

  static String hmacSha256Base64({
    required List<int> secret,
    required String canonicalString,
  }) {
    final digest = Hmac(sha256, secret).convert(utf8.encode(canonicalString));
    return base64Encode(digest.bytes);
  }
}
