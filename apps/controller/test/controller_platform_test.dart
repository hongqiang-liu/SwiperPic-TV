import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image_picker/image_picker.dart';
import 'package:swiper_controller/platform/controller_platform.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('com.swiperapp.controller/platform');

  test('uses the vendor system gallery before Photo Picker', () async {
    final calls = <String>[];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          calls.add(call.method);
          return switch (call.method) {
            'pickImagesWithSystemGallery' => <dynamic>[],
            _ => throw MissingPluginException(call.method),
          };
        });
    addTearDown(
      () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, null),
    );

    final platform = ImagePickerControllerPlatform();
    expect(await platform.pickImages(limit: 50), isEmpty);
    expect(calls, <String>['pickImagesWithSystemGallery']);
  });

  test(
    'uses Photo Picker after the vendor system gallery is unavailable',
    () async {
      final calls = <String>[];
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            calls.add(call.method);
            return switch (call.method) {
              'pickImagesWithSystemGallery' => null,
              'isPhotoPickerAvailable' => true,
              _ => throw MissingPluginException(call.method),
            };
          });
      addTearDown(
        () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(channel, null),
      );
      final imagePicker = _RecordingImagePicker();

      final platform = ImagePickerControllerPlatform(imagePicker: imagePicker);
      expect(await platform.pickImages(limit: 17), isEmpty);
      expect(calls, <String>[
        'pickImagesWithSystemGallery',
        'isPhotoPickerAvailable',
      ]);
      expect(imagePicker.requestedLimit, 17);
    },
  );

  test(
    'uses the document picker when gallery and Photo Picker are unavailable',
    () async {
      final calls = <MethodCall>[];
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            calls.add(call);
            return switch (call.method) {
              'pickImagesWithSystemGallery' => null,
              'isPhotoPickerAvailable' => false,
              'pickImagesWithDocumentPicker' => <dynamic>[],
              _ => throw MissingPluginException(call.method),
            };
          });
      addTearDown(
        () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(channel, null),
      );

      final platform = ImagePickerControllerPlatform();
      expect(await platform.pickImages(limit: 17), isEmpty);
      expect(calls.map((call) => call.method), <String>[
        'pickImagesWithSystemGallery',
        'isPhotoPickerAvailable',
        'pickImagesWithDocumentPicker',
      ]);
      expect(calls.first.arguments, <String, Object>{'limit': 17});
      expect(calls.last.arguments, <String, Object>{'limit': 17});
    },
  );
}

final class _RecordingImagePicker extends ImagePicker {
  int? requestedLimit;

  @override
  Future<List<XFile>> pickMultiImage({
    double? maxWidth,
    double? maxHeight,
    int? imageQuality,
    int? limit,
    bool requestFullMetadata = true,
  }) async {
    requestedLimit = limit;
    return const <XFile>[];
  }
}
