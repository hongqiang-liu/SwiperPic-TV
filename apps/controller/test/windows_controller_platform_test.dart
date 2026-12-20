import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:swiper_controller/platform/controller_platform.dart';

void main() {
  test('Windows UDP discovery parses a TV response', () async {
    final responder = await RawDatagramSocket.bind(
      InternetAddress.loopbackIPv4,
      0,
    );
    final subscription = responder.listen((event) {
      if (event != RawSocketEvent.read) return;
      final request = responder.receive();
      if (request == null ||
          String.fromCharCodes(request.data) != 'SWIPER_DISCOVER_V1') {
        return;
      }
      responder.send(
        'SWIPER_TV_V1|swiper-test|Swiper TV Test|39821|${'a' * 64}'.codeUnits,
        request.address,
        request.port,
      );
    });
    addTearDown(() async {
      await subscription.cancel();
      responder.close();
    });

    final results = await WindowsControllerPlatform(
      discoveryDuration: const Duration(milliseconds: 100),
      discoveryPort: responder.port,
      discoveryAddress: InternetAddress.loopbackIPv4,
    ).discoverTvs();

    expect(results, hasLength(1));
    final tv = results.single as Map<String, Object>;
    expect(tv['deviceId'], 'swiper-test');
    expect(tv['host'], InternetAddress.loopbackIPv4.address);
    expect(tv['port'], 39821);
  });
}
