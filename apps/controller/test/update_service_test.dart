import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:swiper_controller/features/update/update_service.dart';

void main() {
  test('compares semantic versions numerically', () {
    expect(compareVersions('0.1.1', '0.1.0'), greaterThan(0));
    expect(compareVersions('0.10.0', '0.9.9'), greaterThan(0));
    expect(compareVersions('1.0.0', '1.0.0'), 0);
    expect(compareVersions('0.1.0', '0.1.0-debug'), greaterThan(0));
    expect(compareVersions('0.1.0', '0.2.0'), lessThan(0));
  });

  test('rejects malformed update manifests and unsafe file names', () {
    expect(
      () => UpdateManifest.parse('not json'),
      throwsA(isA<UpdateException>()),
    );
    expect(
      () => UpdateManifest.parse(
        jsonEncode(<String, Object>{
          'schemaVersion': 2,
          'version': '0.1.1',
          'tag': 'v0.1.1',
          'assets': <String, Object>{},
        }),
      ),
      throwsA(isA<UpdateException>()),
    );
    final payload = <String, Object>{
      'schemaVersion': 1,
      'version': '0.1.1',
      'tag': 'v0.1.1',
      'assets': <String, Object>{
        'tvAndroid': <String, Object>{
          'fileName': '../evil.apk',
          'sha256': 'a' * 64,
          'sizeBytes': 1,
        },
        'controllerAndroid': <String, Object>{
          'fileName': 'controller.apk',
          'sha256': 'b' * 64,
          'sizeBytes': 1,
        },
        'controllerWindows': <String, Object>{
          'fileName': 'controller.zip',
          'sha256': 'c' * 64,
          'sizeBytes': 1,
        },
      },
    };
    expect(
      () => UpdateManifest.parse(jsonEncode(payload)),
      throwsA(isA<UpdateException>()),
    );
  });

  group('UpdateChecker against a local HTTP server', () {
    late HttpServer server;
    late Directory temporaryDirectory;
    final payload = utf8.encode('swiper-controller-update-binary');

    setUp(() async {
      server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
      temporaryDirectory = Directory.systemTemp.createTempSync(
        'swiper-controller-update-test-',
      );
    });

    tearDown(() async {
      await server.close(force: true);
      temporaryDirectory.deleteSync(recursive: true);
    });

    test('detects an update and streams a verified download', () async {
      final digest = sha256.convert(payload).toString();
      server.listen((request) async {
        if (request.uri.path == '/latest.json') {
          request.response.headers.contentType = ContentType.json;
          request.response.write(
            jsonEncode(<String, Object>{
              'schemaVersion': 1,
              'version': '0.1.1',
              'tag': 'v0.1.1',
              'publishedAt': '2026-12-20T08:00:00Z',
              'notes': '更新说明',
              'assets': <String, Object>{
                'tvAndroid': <String, Object>{
                  'fileName': 'SwiperApp-TV-Android-v0.1.1.apk',
                  'sha256': 'a' * 64,
                  'sizeBytes': 10,
                },
                'controllerAndroid': <String, Object>{
                  'fileName': 'SwiperApp-Controller-Android-v0.1.1.apk',
                  'sha256': digest,
                  'sizeBytes': payload.length,
                },
                'controllerWindows': <String, Object>{
                  'fileName': 'SwiperApp-Controller-Windows-v0.1.1.zip',
                  'sha256': 'c' * 64,
                  'sizeBytes': 10,
                },
              },
            }),
          );
        } else if (request.uri.path ==
            '/download/SwiperApp-Controller-Android-v0.1.1.apk') {
          request.response.add(payload);
        } else {
          request.response.statusCode = HttpStatus.notFound;
        }
        await request.response.close();
      });
      final baseUrl = 'http://127.0.0.1:${server.port}';
      final checker = UpdateChecker(
        platform: UpdatePlatform.controllerAndroid,
        currentVersion: '0.1.0',
        manifestUrl: '$baseUrl/latest.json',
        downloadBaseUrl: '$baseUrl/download/',
      );
      addTearDown(checker.close);

      final result = await checker.check();
      expect(result.updateAvailable, isTrue);
      expect(result.manifest.version, '0.1.1');
      expect(result.manifest.notes, '更新说明');
      expect(result.asset.fileName, 'SwiperApp-Controller-Android-v0.1.1.apk');

      final progress = <int>[];
      final file = await checker.download(
        result.asset,
        temporaryDirectory,
        onProgress: (received, total) => progress.add(received),
      );
      expect(file.readAsBytesSync(), payload);
      expect(progress.last, payload.length);
    });

    test('reports no update when the manifest version is not newer', () async {
      server.listen((request) async {
        request.response.write(
          jsonEncode(<String, Object>{
            'schemaVersion': 1,
            'version': '0.1.0',
            'tag': 'v0.1.0',
            'publishedAt': '2026-12-20T08:00:00Z',
            'assets': <String, Object>{
              'tvAndroid': <String, Object>{
                'fileName': 'tv.apk',
                'sha256': 'a' * 64,
                'sizeBytes': 10,
              },
              'controllerAndroid': <String, Object>{
                'fileName': 'controller.apk',
                'sha256': 'b' * 64,
                'sizeBytes': 10,
              },
              'controllerWindows': <String, Object>{
                'fileName': 'controller.zip',
                'sha256': 'c' * 64,
                'sizeBytes': 10,
              },
            },
          }),
        );
        await request.response.close();
      });
      final baseUrl = 'http://127.0.0.1:${server.port}';
      final checker = UpdateChecker(
        platform: UpdatePlatform.controllerWindows,
        currentVersion: '0.1.0',
        manifestUrl: '$baseUrl/latest.json',
        downloadBaseUrl: '$baseUrl/download/',
      );
      addTearDown(checker.close);

      final result = await checker.check();
      expect(result.updateAvailable, isFalse);
      expect(result.asset.fileName, 'controller.zip');
    });

    test(
      'rejects a download whose SHA-256 differs from the manifest',
      () async {
        server.listen((request) async {
          if (request.uri.path.endsWith('.apk')) {
            request.response.add(payload);
          } else {
            request.response.statusCode = HttpStatus.notFound;
          }
          await request.response.close();
        });
        final baseUrl = 'http://127.0.0.1:${server.port}';
        final checker = UpdateChecker(
          platform: UpdatePlatform.controllerAndroid,
          manifestUrl: '$baseUrl/latest.json',
          downloadBaseUrl: '$baseUrl/download/',
        );
        addTearDown(checker.close);

        final asset = UpdateAsset(
          fileName: 'controller.apk',
          sha256: 'f' * 64,
          sizeBytes: payload.length,
        );
        await expectLater(
          checker.download(asset, temporaryDirectory),
          throwsA(isA<UpdateException>()),
        );
        expect(
          File('${temporaryDirectory.path}/controller.apk').existsSync(),
          isFalse,
        );
        expect(
          File('${temporaryDirectory.path}/controller.apk.part').existsSync(),
          isFalse,
        );
      },
    );
  });
}
