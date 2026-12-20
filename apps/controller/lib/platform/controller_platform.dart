import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:image_picker_android/image_picker_android.dart';
import 'package:image_picker_platform_interface/image_picker_platform_interface.dart';

import 'windows_update_installer.dart';

abstract interface class ControllerPlatform {
  factory ControllerPlatform.forCurrentPlatform() {
    if (Platform.isWindows) return WindowsControllerPlatform();
    return ImagePickerControllerPlatform();
  }

  Future<List<dynamic>> discoverTvs();

  Future<List<dynamic>> pickImages({required int limit});

  Future<List<dynamic>> recoverLostImages();

  Future<String> prepareUpdateDirectory();

  Future<String> installUpdate(String filePath);
}

final class ImagePickerControllerPlatform implements ControllerPlatform {
  ImagePickerControllerPlatform({ImagePicker? imagePicker})
    : _imagePicker = imagePicker ?? ImagePicker() {
    final implementation = ImagePickerPlatform.instance;
    if (implementation is ImagePickerAndroid) {
      implementation.useAndroidPhotoPicker = true;
    }
  }

  static const _channel = MethodChannel('com.swiperapp.controller/platform');
  final ImagePicker _imagePicker;

  @override
  Future<List<dynamic>> discoverTvs() async =>
      await _channel.invokeMethod<List<dynamic>>('discoverTvs') ??
      const <dynamic>[];

  @override
  Future<List<dynamic>> pickImages({required int limit}) async {
    final galleryImages = await _channel.invokeMethod<List<dynamic>>(
      'pickImagesWithSystemGallery',
      <String, Object>{'limit': limit},
    );
    if (galleryImages != null) return galleryImages;

    final hasPhotoPicker =
        await _channel.invokeMethod<bool>('isPhotoPickerAvailable') ?? false;
    if (hasPhotoPicker) {
      try {
        final List<XFile> images;
        if (limit == 1) {
          final image = await _imagePicker.pickImage(
            source: ImageSource.gallery,
            requestFullMetadata: false,
          );
          images = image == null ? const <XFile>[] : <XFile>[image];
        } else {
          images = await _imagePicker.pickMultiImage(
            limit: limit,
            requestFullMetadata: false,
          );
        }
        return _describeImages(images);
      } on PlatformException {
        // A picker can disappear after the availability check during an update.
      }
    }

    return await _channel.invokeMethod<List<dynamic>>(
          'pickImagesWithDocumentPicker',
          <String, Object>{'limit': limit},
        ) ??
        const <dynamic>[];
  }

  @override
  Future<List<dynamic>> recoverLostImages() async {
    final response = await _imagePicker.retrieveLostData();
    if (response.exception case final exception?) throw exception;
    return _describeImages(response.files ?? const <XFile>[]);
  }

  Future<List<dynamic>> _describeImages(List<XFile> images) async {
    return Future.wait<dynamic>(
      images.map((image) async {
        return <String, dynamic>{
          'path': image.path,
          'name': image.name,
          'size': await image.length(),
        };
      }),
    );
  }

  @override
  Future<String> prepareUpdateDirectory() async {
    return await _channel.invokeMethod<String>('prepareUpdateDirectory') ??
        (throw const FileSystemException('无法创建更新目录'));
  }

  @override
  Future<String> installUpdate(String filePath) async {
    return await _channel.invokeMethod<String>(
          'installUpdate',
          <String, Object>{'path': filePath},
        ) ??
        'failed';
  }
}

final class WindowsControllerPlatform implements ControllerPlatform {
  WindowsControllerPlatform({
    this.discoveryDuration = const Duration(seconds: 4),
    this.discoveryPort = 39820,
    InternetAddress? discoveryAddress,
    List<InternetAddress>? bindAddresses,
  }) : discoveryAddress =
           discoveryAddress ?? InternetAddress('255.255.255.255'),
       _bindAddresses = bindAddresses,
       _bindToEachInterface = bindAddresses != null || discoveryAddress == null;

  static const _channel = MethodChannel('com.swiperapp.controller/platform');
  static const _request = 'SWIPER_DISCOVER_V1';
  static const _response = 'SWIPER_TV_V1';

  final Duration discoveryDuration;
  final int discoveryPort;
  final InternetAddress discoveryAddress;
  final List<InternetAddress>? _bindAddresses;
  final bool _bindToEachInterface;

  @override
  Future<List<dynamic>> pickImages({required int limit}) async =>
      await _channel.invokeMethod<List<dynamic>>('pickImages') ??
      const <dynamic>[];

  @override
  Future<List<dynamic>> recoverLostImages() async => const <dynamic>[];

  @override
  Future<String> prepareUpdateDirectory() async {
    final directory = Directory(
      '${Directory.systemTemp.path}${Platform.pathSeparator}swiper-controller-update',
    );
    await directory.create(recursive: true);
    return directory.path;
  }

  @override
  Future<String> installUpdate(String filePath) =>
      WindowsUpdateInstaller.installZip(filePath);

  @override
  Future<List<dynamic>> discoverTvs() async {
    final discovered = <String, Map<String, Object>>{};
    final sockets = <RawDatagramSocket>[];
    final subscriptions = <StreamSubscription<RawSocketEvent>>[];
    try {
      var bindAddresses = await _resolveBindAddresses();
      for (final bindAddress in bindAddresses) {
        try {
          final socket = await RawDatagramSocket.bind(bindAddress, 0);
          socket.broadcastEnabled = true;
          sockets.add(socket);
          subscriptions.add(
            socket.listen((event) {
              if (event != RawSocketEvent.read) return;
              for (
                var packet = socket.receive();
                packet != null;
                packet = socket.receive()
              ) {
                _recordDiscoveryPacket(discovered, packet);
              }
            }),
          );
        } on SocketException {
          // An interface can disappear while Windows is enumerating adapters.
        }
      }
      if (sockets.isEmpty && !bindAddresses.contains(InternetAddress.anyIPv4)) {
        bindAddresses = <InternetAddress>[InternetAddress.anyIPv4];
        final socket = await RawDatagramSocket.bind(bindAddresses.single, 0);
        socket.broadcastEnabled = true;
        sockets.add(socket);
        subscriptions.add(
          socket.listen((event) {
            if (event != RawSocketEvent.read) return;
            final packet = socket.receive();
            if (packet != null) _recordDiscoveryPacket(discovered, packet);
          }),
        );
      }
      final bytes = _request.codeUnits;
      for (final socket in sockets) {
        socket.send(bytes, discoveryAddress, discoveryPort);
      }
      await Future<void>.delayed(discoveryDuration);
      return discovered.values.toList(growable: false);
    } finally {
      await Future.wait(subscriptions.map((item) => item.cancel()));
      for (final socket in sockets) {
        socket.close();
      }
    }
  }

  Future<List<InternetAddress>> _resolveBindAddresses() async {
    if (_bindAddresses case final addresses?) return addresses;
    if (!_bindToEachInterface) {
      return <InternetAddress>[InternetAddress.anyIPv4];
    }

    final interfaces = await NetworkInterface.list(
      type: InternetAddressType.IPv4,
      includeLoopback: false,
    );
    return <InternetAddress>{
      for (final interface in interfaces)
        for (final address in interface.addresses)
          if (!address.isLoopback && !address.isLinkLocal) address,
    }.toList(growable: false);
  }

  void _recordDiscoveryPacket(
    Map<String, Map<String, Object>> discovered,
    Datagram packet,
  ) {
    final List<String> parts;
    try {
      parts = utf8.decode(packet.data, allowMalformed: false).split('|');
    } on FormatException {
      return;
    }
    if (parts.length != 5 || parts.first != _response) return;
    final httpsPort = int.tryParse(parts[3]);
    if (httpsPort == null || !RegExp(r'^[0-9a-f]{64}$').hasMatch(parts[4])) {
      return;
    }
    discovered[parts[1]] = <String, Object>{
      'deviceId': parts[1],
      'name': parts[2],
      'host': packet.address.address,
      'port': httpsPort,
      'fingerprint': parts[4],
    };
  }
}
