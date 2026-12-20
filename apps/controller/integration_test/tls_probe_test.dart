import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:swiper_protocol/swiper_protocol.dart';

const _host = String.fromEnvironment(
  'SWIPER_PROBE_HOST',
  defaultValue: '127.0.0.1',
);
const _port = int.fromEnvironment('SWIPER_PROBE_PORT', defaultValue: 39821);
const _fingerprint = String.fromEnvironment('SWIPER_PROBE_FINGERPRINT');

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  setUpAll(() {
    expect(
      _fingerprint,
      matches(RegExp(r'^[0-9a-f]{64}$')),
      reason: 'Pass SWIPER_PROBE_FINGERPRINT with --dart-define.',
    );
  });

  testWidgets('Android client pins certificate and streams an image', (
    tester,
  ) async {
    final temporaryDirectory = await Directory.systemTemp.createTemp(
      'swiper-tls-probe-',
    );
    addTearDown(() => temporaryDirectory.delete(recursive: true));
    final image = File('${temporaryDirectory.path}/probe.png');
    await image.writeAsBytes(_solidRgbPng(width: 1, height: 1), flush: true);

    final result = await const TlsProbeClient().uploadFile(
      host: _host,
      port: _port,
      certificateSha256: _fingerprint,
      image: image,
    );

    expect(jsonDecode(result.helloBody), isA<Map<String, Object?>>());
    final upload = jsonDecode(result.uploadBody) as Map<String, Object?>;
    expect(upload['state'], 'VERIFIED');
    expect(upload['sha256'], result.contentSha256);
  });

  testWidgets('Android client streams a generated 4K image', (tester) async {
    final temporaryDirectory = await Directory.systemTemp.createTemp(
      'swiper-4k-probe-',
    );
    addTearDown(() => temporaryDirectory.delete(recursive: true));
    final image = File('${temporaryDirectory.path}/probe-4k.png');
    await image.writeAsBytes(
      _solidRgbPng(width: 3840, height: 2160),
      flush: true,
    );

    final result = await const TlsProbeClient().uploadFile(
      host: _host,
      port: _port,
      certificateSha256: _fingerprint,
      image: image,
    );

    final upload = jsonDecode(result.uploadBody) as Map<String, Object?>;
    expect(upload['state'], 'VERIFIED');
    expect(upload['sha256'], result.contentSha256);
  });

  testWidgets('Android client rejects a different certificate fingerprint', (
    tester,
  ) async {
    final temporaryDirectory = await Directory.systemTemp.createTemp(
      'swiper-bad-pin-probe-',
    );
    addTearDown(() => temporaryDirectory.delete(recursive: true));
    final image = File('${temporaryDirectory.path}/probe.png');
    await image.writeAsBytes(_solidRgbPng(width: 1, height: 1), flush: true);
    final incorrectFingerprint = _fingerprint.startsWith('0')
        ? '1${_fingerprint.substring(1)}'
        : '0${_fingerprint.substring(1)}';

    await expectLater(
      const TlsProbeClient().uploadFile(
        host: _host,
        port: _port,
        certificateSha256: incorrectFingerprint,
        image: image,
      ),
      throwsA(isA<HandshakeException>()),
    );
  });
}

List<int> _solidRgbPng({required int width, required int height}) {
  final bytes = <int>[137, 80, 78, 71, 13, 10, 26, 10];
  final header = <int>[];
  _addUint32(header, width);
  _addUint32(header, height);
  header.addAll([8, 2, 0, 0, 0]);
  _addPngChunk(bytes, 'IHDR', header);
  final scanlines = List<int>.filled(height * (1 + width * 3), 0);
  _addPngChunk(bytes, 'IDAT', ZLibEncoder().convert(scanlines));
  _addPngChunk(bytes, 'IEND', const []);
  return bytes;
}

void _addPngChunk(List<int> target, String type, List<int> data) {
  _addUint32(target, data.length);
  final chunk = <int>[...type.codeUnits, ...data];
  target.addAll(chunk);
  _addUint32(target, _crc32(chunk));
}

void _addUint32(List<int> target, int value) {
  target.addAll([
    (value >> 24) & 0xff,
    (value >> 16) & 0xff,
    (value >> 8) & 0xff,
    value & 0xff,
  ]);
}

int _crc32(List<int> bytes) {
  var crc = 0xffffffff;
  for (final byte in bytes) {
    crc ^= byte;
    for (var bit = 0; bit < 8; bit += 1) {
      crc = (crc >> 1) ^ (0xedb88320 & -(crc & 1));
    }
  }
  return (crc ^ 0xffffffff) & 0xffffffff;
}
