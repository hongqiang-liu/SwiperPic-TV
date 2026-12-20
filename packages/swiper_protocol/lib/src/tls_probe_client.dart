import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';

import 'request_signature.dart';

class TlsProbeResult {
  const TlsProbeResult({
    required this.helloBody,
    required this.uploadBody,
    required this.contentSha256,
  });

  final String helloBody;
  final String uploadBody;
  final String contentSha256;
}

class TlsPlaylistItem {
  const TlsPlaylistItem({
    required this.image,
    required this.durationMs,
    this.fitMode = 'FIT',
    this.transitionType = 'NONE',
    this.transitionDurationMs = 0,
  });

  final File image;
  final int durationMs;
  final String fitMode;
  final String transitionType;
  final int transitionDurationMs;
}

class TlsPlaylistPublishResult {
  const TlsPlaylistPublishResult({
    required this.playlistId,
    required this.itemCount,
    required this.responseBody,
  });

  final String playlistId;
  final int itemCount;
  final String responseBody;
}

class TlsDiscoveredDevice {
  const TlsDiscoveredDevice({
    required this.deviceId,
    required this.name,
    required this.host,
    required this.port,
    required this.certificateSha256,
  });

  final String deviceId;
  final String name;
  final String host;
  final int port;
  final String certificateSha256;
}

class TlsProbeClient {
  const TlsProbeClient({this.connectionTimeout = const Duration(seconds: 5)});

  final Duration connectionTimeout;

  Future<TlsDiscoveredDevice> discoverDevice({
    required String host,
    required int port,
  }) async {
    if (host.trim().isEmpty || port < 1 || port > 65535) {
      throw ArgumentError('A valid host and port are required.');
    }
    String? observedFingerprint;
    final client = HttpClient(
      context: SecurityContext(withTrustedRoots: false),
    );
    client.connectionTimeout = connectionTimeout;
    client.badCertificateCallback =
        (certificate, certificateHost, certificatePort) {
          if (certificateHost != host || certificatePort != port) return false;
          observedFingerprint = RequestSignature.sha256Hex(certificate.der);
          return true;
        };
    try {
      final request = await client.getUrl(
        Uri(scheme: 'https', host: host, port: port, path: '/v1/hello'),
      );
      final responseBody = await _readResponse(await request.close());
      final root = jsonDecode(responseBody);
      if (root is! Map<String, dynamic>) {
        throw const FormatException('TV hello response must be an object.');
      }
      final fingerprint = observedFingerprint;
      final advertisedFingerprint = root['certificateSha256'] as String?;
      if (fingerprint == null ||
          advertisedFingerprint == null ||
          fingerprint != advertisedFingerprint.toLowerCase()) {
        throw const TlsException(
          'TV certificate does not match its advertised fingerprint.',
        );
      }
      return TlsDiscoveredDevice(
        deviceId: root['deviceId'] as String? ?? '$host:$port',
        name: root['deviceName'] as String? ?? 'Swiper TV',
        host: host,
        port: port,
        certificateSha256: fingerprint,
      );
    } finally {
      client.close(force: true);
    }
  }

  Future<TlsPlaylistPublishResult> publishPlaylist({
    required String host,
    required int port,
    required String certificateSha256,
    required List<TlsPlaylistItem> items,
    String? playlistName,
    bool loop = true,
  }) async {
    final normalizedFingerprint = _validateFingerprint(certificateSha256);
    if (items.isEmpty || items.length > 200) {
      throw ArgumentError.value(items.length, 'items', 'Expected 1–200 items.');
    }
    for (final item in items) {
      if (!item.image.existsSync()) {
        throw ArgumentError.value(
          item.image.path,
          'items',
          'File does not exist.',
        );
      }
      if (item.durationMs < 2000 || item.durationMs > 300000) {
        throw ArgumentError.value(
          item.durationMs,
          'items',
          'Duration must be between 2000 and 300000 ms.',
        );
      }
      if (item.fitMode != 'FIT' && item.fitMode != 'FILL') {
        throw ArgumentError.value(
          item.fitMode,
          'items',
          'Unsupported fit mode.',
        );
      }
      if (!const {
        'NONE',
        'FADE',
        'SLIDE_LEFT',
        'SLIDE_RIGHT',
        'KEN_BURNS',
      }.contains(item.transitionType)) {
        throw ArgumentError.value(
          item.transitionType,
          'items',
          'Unsupported transition type.',
        );
      }
      if (item.transitionDurationMs < 0 || item.transitionDurationMs > 3000) {
        throw ArgumentError.value(
          item.transitionDurationMs,
          'items',
          'Transition duration must be between 0 and 3000 ms.',
        );
      }
    }

    var pinObserved = false;
    final client = _createPinnedClient(
      host: host,
      port: port,
      fingerprint: normalizedFingerprint,
      onPinObserved: () => pinObserved = true,
    );
    try {
      final helloRequest = await client.getUrl(
        Uri(scheme: 'https', host: host, port: port, path: '/v1/hello'),
      );
      await _readResponse(await helloRequest.close());
      if (!pinObserved) {
        throw const TlsException('Pinned certificate was not observed.');
      }

      final playlistItems = <Map<String, Object?>>[];
      for (var index = 0; index < items.length; index += 1) {
        final item = items[index];
        final contentHash = (await sha256.bind(item.image.openRead()).single)
            .toString();
        final upload = await client.openUrl(
          'PUT',
          Uri(
            scheme: 'https',
            host: host,
            port: port,
            path: '/v1/assets/$contentHash',
          ),
        );
        upload.contentLength = await item.image.length();
        upload.headers.set('X-Content-SHA256', contentHash);
        upload.headers.contentType = ContentType.binary;
        await upload.addStream(item.image.openRead());
        await _readResponse(await upload.close());
        playlistItems.add({
          'itemId': 'item-${index + 1}-${contentHash.substring(0, 12)}',
          'assetId': 'sha256-$contentHash',
          'durationMs': item.durationMs,
          'fitMode': item.fitMode,
          'transition': {
            'type': item.transitionType,
            'durationMs': item.transitionDurationMs,
          },
        });
      }

      final now = DateTime.now();
      final playlistId = 'playlist-${now.microsecondsSinceEpoch}';
      final normalizedPlaylistName = playlistName?.trim();
      final playlist = <String, Object?>{
        'schemaVersion': 1,
        'playlistId': playlistId,
        'revision': 1,
        'name': normalizedPlaylistName?.isNotEmpty == true
            ? normalizedPlaylistName
            : '播放任务 ${_formatTaskTime(now)}',
        'items': playlistItems,
        'playback': {
          'loop': loop,
          'order': 'SEQUENTIAL',
          'backgroundColor': '#000000',
        },
        'audio': null,
      };
      final body = utf8.encode(jsonEncode(playlist));
      final commit = await client.openUrl(
        'PUT',
        Uri(scheme: 'https', host: host, port: port, path: '/v1/playlist'),
      );
      commit.contentLength = body.length;
      commit.headers.contentType = ContentType.json;
      commit.add(body);
      final responseBody = await _readResponse(await commit.close());
      return TlsPlaylistPublishResult(
        playlistId: playlistId,
        itemCount: items.length,
        responseBody: responseBody,
      );
    } finally {
      client.close(force: true);
    }
  }

  Future<TlsProbeResult> uploadFile({
    required String host,
    required int port,
    required String certificateSha256,
    required File image,
  }) async {
    final normalizedFingerprint = _validateFingerprint(certificateSha256);
    if (!image.existsSync()) {
      throw ArgumentError.value(image.path, 'image', 'File does not exist.');
    }

    var pinObserved = false;
    final client = _createPinnedClient(
      host: host,
      port: port,
      fingerprint: normalizedFingerprint,
      onPinObserved: () => pinObserved = true,
    );

    try {
      final helloRequest = await client.getUrl(
        Uri(scheme: 'https', host: host, port: port, path: '/v1/hello'),
      );
      final helloBody = await _readResponse(await helloRequest.close());
      if (!pinObserved) {
        throw const TlsException('Pinned certificate was not observed.');
      }

      final contentSha256 = (await sha256.bind(image.openRead()).single)
          .toString();
      final upload = await client.openUrl(
        'PUT',
        Uri(scheme: 'https', host: host, port: port, path: '/v1/probe/image'),
      );
      upload.contentLength = await image.length();
      upload.headers.set('X-Content-SHA256', contentSha256);
      upload.headers.contentType = ContentType.binary;
      await upload.addStream(image.openRead());
      final uploadBody = await _readResponse(await upload.close());

      return TlsProbeResult(
        helloBody: helloBody,
        uploadBody: uploadBody,
        contentSha256: contentSha256,
      );
    } finally {
      client.close(force: true);
    }
  }

  String _validateFingerprint(String fingerprint) {
    final normalized = fingerprint.toLowerCase();
    if (!RegExp(r'^[0-9a-f]{64}$').hasMatch(normalized)) {
      throw ArgumentError.value(
        fingerprint,
        'certificateSha256',
        'Expected 64 hexadecimal characters.',
      );
    }
    return normalized;
  }

  HttpClient _createPinnedClient({
    required String host,
    required int port,
    required String fingerprint,
    required void Function() onPinObserved,
  }) {
    final client = HttpClient(
      context: SecurityContext(withTrustedRoots: false),
    );
    client.connectionTimeout = connectionTimeout;
    client.badCertificateCallback =
        (certificate, certificateHost, certificatePort) {
          final observed = RequestSignature.sha256Hex(certificate.der);
          onPinObserved();
          return certificateHost == host &&
              certificatePort == port &&
              observed == fingerprint;
        };
    return client;
  }
}

String _formatTaskTime(DateTime value) {
  String twoDigits(int number) => number.toString().padLeft(2, '0');
  return '${value.year}-${twoDigits(value.month)}-${twoDigits(value.day)} '
      '${twoDigits(value.hour)}:${twoDigits(value.minute)}:${twoDigits(value.second)}';
}

Future<String> _readResponse(HttpClientResponse response) async {
  final body = await utf8.decoder.bind(response).join();
  if (response.statusCode < 200 || response.statusCode >= 300) {
    throw HttpException('TV returned ${response.statusCode}: $body');
  }
  return body;
}
