import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:swiper_controller/app/app_dependencies.dart';
import 'package:swiper_controller/app/swiper_app.dart';
import 'package:swiper_controller/platform/controller_platform.dart';

void main() {
  testWidgets(
    'empty workflow explains discovery, image selection, and publish',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(400, 800));
      addTearDown(() => tester.binding.setSurfaceSize(null));

      await tester.pumpWidget(_app(const <dynamic>[]));
      await tester.pumpAndSettle();

      expect(find.text('1. 选择 TV'), findsOneWidget);
      expect(find.text('2. 设置播放任务'), findsOneWidget);
      expect(find.text('3. 选择图片并编排'), findsOneWidget);
      expect(find.text('整体循环播放'), findsOneWidget);
      expect(find.text('统一播放时长'), findsOneWidget);
      expect(find.text('淡入'), findsOneWidget);
      expect(
        tester.widget<TextField>(find.byType(TextField).first).controller!.text,
        startsWith('播放任务 '),
      );
      expect(find.text('尚未发现 TV'), findsOneWidget);
      expect(find.text('尚未选择图片'), findsOneWidget);
      final publish = tester.widget<FilledButton>(
        find.byType(FilledButton).last,
      );
      expect(publish.onPressed, isNull);
    },
  );

  testWidgets('discovered TV is shown and selected', (tester) async {
    await tester.binding.setSurfaceSize(const Size(1200, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));

    await tester.pumpWidget(
      _app(<dynamic>[
        <String, dynamic>{
          'deviceId': 'swiper-test',
          'name': 'Swiper TV HUAWEI',
          'host': '192.168.1.20',
          'port': 39821,
          'fingerprint': 'a' * 64,
        },
      ]),
    );
    await tester.pumpAndSettle();

    expect(find.text('Swiper TV HUAWEI'), findsOneWidget);
    expect(find.textContaining('192.168.1.20:39821'), findsOneWidget);
    expect(find.byIcon(Icons.check_circle), findsOneWidget);
  });

  testWidgets('uses the light system theme by default and can switch to dark', (
    tester,
  ) async {
    tester.platformDispatcher.platformBrightnessTestValue = Brightness.light;
    addTearDown(tester.platformDispatcher.clearPlatformBrightnessTestValue);

    await tester.pumpWidget(_app(const <dynamic>[]));
    await tester.pumpAndSettle();
    expect(
      Theme.of(tester.element(find.byType(Scaffold))).brightness,
      Brightness.light,
    );

    await tester.tap(find.byTooltip('切换到暗色主题'));
    await tester.pumpAndSettle();

    expect(
      Theme.of(tester.element(find.byType(Scaffold))).brightness,
      Brightness.dark,
    );
    expect(find.byTooltip('切换到亮色主题'), findsOneWidget);
  });

  testWidgets('follows a dark system theme until manually overridden', (
    tester,
  ) async {
    tester.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    addTearDown(tester.platformDispatcher.clearPlatformBrightnessTestValue);

    await tester.pumpWidget(_app(const <dynamic>[]));
    await tester.pumpAndSettle();

    expect(
      Theme.of(tester.element(find.byType(Scaffold))).brightness,
      Brightness.dark,
    );
    expect(find.byTooltip('切换到亮色主题'), findsOneWidget);
  });

  testWidgets('limits a task to 50 readable images no larger than 30 MiB', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(400, 800));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final directory = Directory.systemTemp.createTempSync(
      'swiper-controller-images-',
    );
    addTearDown(() => directory.deleteSync(recursive: true));
    final picked = <dynamic>[];
    final pixel = base64Decode(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
    );
    final oversized = File('${directory.path}/oversized.jpg')
      ..writeAsBytesSync(pixel);
    picked.add(<String, dynamic>{
      'path': oversized.path,
      'name': 'oversized.jpg',
      'size': 30 * 1024 * 1024 + 1,
    });
    for (var index = 0; index < 51; index += 1) {
      final file = File('${directory.path}/image-$index.jpg')
        ..writeAsBytesSync(pixel);
      picked.add(<String, dynamic>{
        'path': file.path,
        'name': 'image-$index.jpg',
        'size': file.lengthSync(),
      });
    }
    final platform = _FakeControllerPlatform(const <dynamic>[], picked: picked);

    await tester.pumpWidget(
      SwiperApp(
        dependencies: const AppDependencies(logLevel: AppLogLevel.debug),
        platform: platform,
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('选择图片（0/50）'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));

    expect(platform.lastPickLimit, 50);
    expect(
      tester
          .widget<ReorderableListView>(find.byType(ReorderableListView))
          .itemCount,
      50,
    );
    expect(find.textContaining('oversized.jpg'), findsNothing);
    expect(find.text('50. image-49.jpg'), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.widgetWithText(FilledButton, '选择图片（50/50）'),
          )
          .onPressed,
      isNull,
    );
  });

  testWidgets('requires two back presses within two seconds to exit', (
    tester,
  ) async {
    var exitCalls = 0;
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      SystemChannels.platform,
      (call) async {
        if (call.method == 'SystemNavigator.pop') exitCalls += 1;
        return null;
      },
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        null,
      ),
    );
    await tester.pumpWidget(_app(const <dynamic>[]));
    await tester.pumpAndSettle();

    await tester.binding.handlePopRoute();
    await tester.pump();
    expect(find.text('再按一次返回键退出'), findsOneWidget);
    expect(exitCalls, 0);

    await tester.binding.handlePopRoute();
    await tester.pump();
    expect(exitCalls, 1);
  });
}

Widget _app(List<dynamic> discovered) => SwiperApp(
  dependencies: const AppDependencies(logLevel: AppLogLevel.debug),
  platform: _FakeControllerPlatform(discovered),
);

final class _FakeControllerPlatform implements ControllerPlatform {
  _FakeControllerPlatform(this.discovered, {this.picked = const <dynamic>[]});

  final List<dynamic> discovered;
  final List<dynamic> picked;
  int? lastPickLimit;

  @override
  Future<List<dynamic>> discoverTvs() async => discovered;

  @override
  Future<List<dynamic>> pickImages({required int limit}) async {
    lastPickLimit = limit;
    return picked;
  }

  @override
  Future<List<dynamic>> recoverLostImages() async => const <dynamic>[];

  @override
  Future<String> prepareUpdateDirectory() async => Directory.systemTemp.path;

  @override
  Future<String> installUpdate(String filePath) async => 'started';
}
