import 'package:flutter_test/flutter_test.dart';
import 'package:swiper_controller/platform/controller_platform.dart';
import 'package:swiper_protocol/swiper_protocol.dart';

void main() {
  const runLiveTest = bool.fromEnvironment('SWIPER_LIVE_WINDOWS_DISCOVERY');
  const expectedName = String.fromEnvironment(
    'SWIPER_LIVE_TV_NAME_CONTAINS',
    defaultValue: 'BAH3-W59',
  );

  test('Windows host discovers the configured TV over UDP', () async {
    final results = await WindowsControllerPlatform().discoverTvs();

    expect(
      results.whereType<Map<dynamic, dynamic>>(),
      contains(
        isA<Map<dynamic, dynamic>>()
            .having((tv) => tv['name'], 'name', contains(expectedName))
            .having(
              (tv) => tv['fingerprint'],
              'fingerprint',
              matches(r'^[0-9a-f]{64}$'),
            ),
      ),
    );
  }, skip: !runLiveTest);

  test('Windows host directly connects to the configured TV', () async {
    final tv =
        await const TlsProbeClient(
          connectionTimeout: Duration(seconds: 8),
        ).discoverDevice(
          host: const String.fromEnvironment(
            'SWIPER_LIVE_TV_HOST',
            defaultValue: '172.16.131.172',
          ),
          port: const int.fromEnvironment(
            'SWIPER_LIVE_TV_PORT',
            defaultValue: 39821,
          ),
        );

    expect(tv.name, contains(expectedName));
    expect(tv.port, greaterThan(0));
    expect(tv.certificateSha256, matches(r'^[0-9a-f]{64}$'));
  }, skip: !runLiveTest);
}
