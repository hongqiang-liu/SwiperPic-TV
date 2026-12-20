import 'dart:convert';
import 'dart:io';

import 'package:swiper_protocol/swiper_protocol.dart';
import 'package:test/test.dart';

final _fixtureRoot = Directory('../../contracts/fixtures').absolute;

Map<String, Object?> _readObject(String relativePath) {
  final text = File('${_fixtureRoot.path}/$relativePath').readAsStringSync();
  return (jsonDecode(text) as Map).cast<String, Object?>();
}

void main() {
  test('every manifest payload is valid JSON with declared expectations', () {
    final manifest = _readObject('manifest.json');
    final cases = manifest['cases']! as List<Object?>;

    expect(cases, hasLength(17));
    for (final entry in cases) {
      final fixture = (entry! as Map).cast<String, Object?>();
      final path = fixture['path']! as String;
      expect(_readObject(path), isNotEmpty, reason: path);
      if (fixture['valid'] == false) {
        expect(fixture['expectedError'], isA<String>(), reason: path);
      }
    }
  });

  test('SHA-256 vectors match exact UTF-8 bytes', () {
    final fixture = _readObject('vectors/sha256.json');
    final vectors = fixture['vectors']! as List<Object?>;

    for (final entry in vectors) {
      final vector = (entry! as Map).cast<String, Object?>();
      final inputHex = vector['inputHex']! as String;
      final bytes = <int>[
        for (var offset = 0; offset < inputHex.length; offset += 2)
          int.parse(inputHex.substring(offset, offset + 2), radix: 16),
      ];
      expect(utf8.decode(bytes), vector['inputUtf8']);
      expect(RequestSignature.sha256Hex(bytes), vector['expectedHex']);
    }
  });

  test('canonical request and HMAC-SHA256 vector match', () {
    final vector = _readObject('vectors/hmac-sha256.json');
    final request = (vector['request']! as Map).cast<String, Object?>();
    final canonical = RequestSignature.canonicalString(
      method: request['method']! as String,
      pathWithQuery: request['pathWithUnsortedQuery']! as String,
      keyId: request['keyId']! as String,
      counter: request['counter']! as int,
      nonce: request['nonce']! as String,
      contentSha256: request['contentSha256']! as String,
    );

    expect(canonical, vector['canonicalString']);
    expect(
      utf8
          .encode(canonical)
          .map((byte) => byte.toRadixString(16).padLeft(2, '0'))
          .join(),
      vector['canonicalUtf8Hex'],
    );
    expect(
      RequestSignature.hmacSha256Base64(
        secret: base64Decode(vector['secretBase64']! as String),
        canonicalString: canonical,
      ),
      vector['expectedSignatureBase64'],
    );
  });
}
