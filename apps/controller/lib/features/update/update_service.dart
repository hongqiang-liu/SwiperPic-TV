import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';

const String kCurrentAppVersion = String.fromEnvironment(
  'SWIPERAPP_VERSION',
  defaultValue: '0.1.0',
);
const String kUpdateManifestUrl =
    'https://github.com/hongqiang-liu/SwiperPic-TV/releases/latest/download/latest.json';
const String kUpdateDownloadBaseUrl =
    'https://github.com/hongqiang-liu/SwiperPic-TV/releases/latest/download/';

final RegExp _versionPattern = RegExp(
  r'^([0-9]+)\.([0-9]+)\.([0-9]+)(?:[-+][0-9A-Za-z.-]+)?$',
);
final RegExp _sha256Pattern = RegExp(r'^[0-9a-f]{64}$');
final RegExp _fileNamePattern = RegExp(
  r'^[A-Za-z0-9][A-Za-z0-9._-]*\.(apk|zip)$',
);

enum UpdatePlatform { tvAndroid, controllerAndroid, controllerWindows }

final class UpdateAsset {
  const UpdateAsset({
    required this.fileName,
    required this.sha256,
    required this.sizeBytes,
  });

  factory UpdateAsset.fromJson(Object? value) {
    final map = _asMap(value, '更新素材');
    final fileName = map['fileName'];
    final sha256 = map['sha256'];
    final sizeBytes = map['sizeBytes'];
    if (fileName is! String ||
        !_fileNamePattern.hasMatch(fileName) ||
        fileName.contains('..')) {
      throw const UpdateException('更新包文件名无效');
    }
    if (sha256 is! String || !_sha256Pattern.hasMatch(sha256)) {
      throw const UpdateException('更新包 SHA-256 无效');
    }
    if (sizeBytes is! int || sizeBytes <= 0) {
      throw const UpdateException('更新包大小无效');
    }
    return UpdateAsset(
      fileName: fileName,
      sha256: sha256,
      sizeBytes: sizeBytes,
    );
  }

  final String fileName;
  final String sha256;
  final int sizeBytes;
}

final class UpdateManifest {
  const UpdateManifest({
    required this.version,
    required this.tag,
    required this.notes,
    required this.assets,
  });

  factory UpdateManifest.parse(String body) {
    final Object? decoded;
    try {
      decoded = jsonDecode(body);
    } on FormatException {
      throw const UpdateException('更新清单不是有效的 JSON');
    }
    final map = _asMap(decoded, '更新清单');
    if (map['schemaVersion'] != 1) {
      throw const UpdateException('不支持的更新清单版本');
    }
    final version = map['version'];
    final tag = map['tag'];
    if (version is! String || !_versionPattern.hasMatch(version)) {
      throw const UpdateException('更新清单版本号无效');
    }
    if (tag is! String || !tag.startsWith('v')) {
      throw const UpdateException('更新清单标签无效');
    }
    final notes = map['notes'];
    if (notes != null && notes is! String) {
      throw const UpdateException('更新说明格式无效');
    }
    final assetsMap = _asMap(map['assets'], '更新素材列表');
    final assets = <UpdatePlatform, UpdateAsset>{
      UpdatePlatform.tvAndroid: UpdateAsset.fromJson(assetsMap['tvAndroid']),
      UpdatePlatform.controllerAndroid: UpdateAsset.fromJson(
        assetsMap['controllerAndroid'],
      ),
      UpdatePlatform.controllerWindows: UpdateAsset.fromJson(
        assetsMap['controllerWindows'],
      ),
    };
    return UpdateManifest(
      version: version,
      tag: tag,
      notes: notes is String ? notes : '',
      assets: assets,
    );
  }

  final String version;
  final String tag;
  final String notes;
  final Map<UpdatePlatform, UpdateAsset> assets;

  UpdateAsset assetFor(UpdatePlatform platform) => assets[platform]!;
}

final class UpdateCheckResult {
  const UpdateCheckResult({
    required this.manifest,
    required this.asset,
    required this.updateAvailable,
  });

  final UpdateManifest manifest;
  final UpdateAsset asset;
  final bool updateAvailable;
}

final class UpdateException implements Exception {
  const UpdateException(this.message);

  final String message;

  @override
  String toString() => message;
}

final class UpdateChecker {
  UpdateChecker({
    required this.platform,
    String? currentVersion,
    String? manifestUrl,
    String? downloadBaseUrl,
    HttpClient? httpClient,
  }) : currentVersion = currentVersion ?? kCurrentAppVersion,
       manifestUrl = manifestUrl ?? kUpdateManifestUrl,
       downloadBaseUrl = downloadBaseUrl ?? kUpdateDownloadBaseUrl,
       _client =
           httpClient ??
           (HttpClient()..connectionTimeout = const Duration(seconds: 15)),
       _ownsClient = httpClient == null;

  final UpdatePlatform platform;
  final String currentVersion;
  final String manifestUrl;
  final String downloadBaseUrl;
  final HttpClient _client;
  final bool _ownsClient;

  void close() {
    if (_ownsClient) _client.close(force: true);
  }

  Future<UpdateCheckResult> check() async {
    final request = await _request(manifestUrl, '获取更新清单');
    request.headers.set(HttpHeaders.acceptHeader, 'application/json');
    request.headers.set(HttpHeaders.cacheControlHeader, 'no-cache');
    final response = await _closeRequest(request, '获取更新清单');
    final bytes = await _readLimited(response, 256 * 1024);
    if (response.statusCode != HttpStatus.ok) {
      throw UpdateException('服务器返回 HTTP ${response.statusCode}');
    }
    final String body;
    try {
      body = utf8.decode(bytes);
    } on FormatException {
      throw const UpdateException('更新清单编码无效');
    }
    final manifest = UpdateManifest.parse(body);
    final asset = manifest.assetFor(platform);
    return UpdateCheckResult(
      manifest: manifest,
      asset: asset,
      updateAvailable: compareVersions(manifest.version, currentVersion) > 0,
    );
  }

  Future<File> download(
    UpdateAsset asset,
    Directory directory, {
    void Function(int received, int total)? onProgress,
  }) async {
    await directory.create(recursive: true);
    final separator = Platform.pathSeparator;
    final target = File('${directory.path}$separator${asset.fileName}');
    final temporary = File('${target.path}.part');
    final request = await _request(
      '$downloadBaseUrl${asset.fileName}',
      '下载更新包',
    );
    final response = await _closeRequest(request, '下载更新包');
    if (response.statusCode != HttpStatus.ok) {
      unawaited(response.drain<void>());
      throw UpdateException('下载更新包失败：HTTP ${response.statusCode}');
    }
    final digestSink = _DigestSink();
    final hashSink = sha256.startChunkedConversion(digestSink);
    IOSink? output;
    var received = 0;
    try {
      output = temporary.openWrite();
      await for (final chunk in response.timeout(const Duration(seconds: 60))) {
        received += chunk.length;
        if (received > asset.sizeBytes) {
          throw const UpdateException('下载文件大小超过清单声明');
        }
        hashSink.add(chunk);
        output.add(chunk);
        onProgress?.call(received, asset.sizeBytes);
      }
      await output.flush();
      await output.close();
      output = null;
      hashSink.close();
      if (received != asset.sizeBytes) {
        throw const UpdateException('下载文件大小与清单不一致');
      }
      if (digestSink.digest.toString() != asset.sha256) {
        throw const UpdateException('安装包 SHA-256 校验失败');
      }
      if (await target.exists()) {
        await target.delete();
      }
      return await temporary.rename(target.path);
    } catch (error) {
      if (output != null) {
        try {
          await output.close();
        } catch (_) {
          // Keep the original download failure.
        }
      }
      try {
        if (await temporary.exists()) await temporary.delete();
      } catch (_) {
        // A leftover .part file is retried on the next update.
      }
      if (error is TimeoutException) {
        throw const UpdateException('下载更新包超时');
      }
      rethrow;
    }
  }

  Future<HttpClientRequest> _request(String url, String action) async {
    try {
      return await _client
          .getUrl(Uri.parse(url))
          .timeout(const Duration(seconds: 15));
    } on TimeoutException {
      throw UpdateException('$action超时');
    } on SocketException catch (error) {
      throw UpdateException('$action失败：${error.message}');
    } on HandshakeException catch (error) {
      throw UpdateException('$action失败：${error.message}');
    }
  }

  Future<HttpClientResponse> _closeRequest(
    HttpClientRequest request,
    String action,
  ) async {
    try {
      return await request.close().timeout(const Duration(seconds: 30));
    } on TimeoutException {
      throw UpdateException('$action超时');
    } on SocketException catch (error) {
      throw UpdateException('$action失败：${error.message}');
    } on HandshakeException catch (error) {
      throw UpdateException('$action失败：${error.message}');
    }
  }

  Future<List<int>> _readLimited(
    HttpClientResponse response,
    int maxBytes,
  ) async {
    final builder = BytesBuilder(copy: false);
    await for (final chunk in response.timeout(const Duration(seconds: 15))) {
      if (builder.length + chunk.length > maxBytes) {
        throw const UpdateException('更新清单过大');
      }
      builder.add(chunk);
    }
    return builder.takeBytes();
  }
}

int compareVersions(String left, String right) {
  final leftParts = _parseVersion(left);
  final rightParts = _parseVersion(right);
  for (var index = 0; index < 3; index += 1) {
    final difference = leftParts[index].compareTo(rightParts[index]);
    if (difference != 0) return difference;
  }
  final leftPrerelease = left.contains('-');
  final rightPrerelease = right.contains('-');
  if (leftPrerelease == rightPrerelease) return 0;
  return leftPrerelease ? -1 : 1;
}

List<int> _parseVersion(String value) {
  final match = _versionPattern.firstMatch(value.trim());
  if (match == null) throw FormatException('无效版本号：$value');
  return <int>[
    int.parse(match.group(1)!),
    int.parse(match.group(2)!),
    int.parse(match.group(3)!),
  ];
}

Map<String, Object?> _asMap(Object? value, String label) {
  if (value is Map<String, Object?>) return value;
  if (value is Map) {
    return <String, Object?>{
      for (final entry in value.entries)
        if (entry.key is String) entry.key as String: entry.value,
    };
  }
  throw UpdateException('$label格式无效');
}

final class _DigestSink implements Sink<Digest> {
  Digest? _digest;

  Digest get digest => _digest ?? sha256.convert(const <int>[]);

  @override
  void add(Digest data) {
    _digest = data;
  }

  @override
  void close() {}
}
