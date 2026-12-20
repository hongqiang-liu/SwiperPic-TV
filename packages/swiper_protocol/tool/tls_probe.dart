import 'dart:io';

import 'package:swiper_protocol/swiper_protocol.dart';

Never _usage([String? message]) {
  if (message != null) stderr.writeln(message);
  stderr.writeln(
    'Usage: dart run tool/tls_probe.dart '
    '--host <host> --port <port> --fingerprint <sha256> --file <image>',
  );
  exit(64);
}

Future<void> main(List<String> arguments) async {
  final options = <String, String>{};
  for (var index = 0; index < arguments.length; index += 2) {
    if (index + 1 >= arguments.length || !arguments[index].startsWith('--')) {
      _usage('Invalid arguments.');
    }
    options[arguments[index].substring(2)] = arguments[index + 1];
  }
  final host = options['host'] ?? _usage('Missing --host.');
  final port = int.tryParse(options['port'] ?? '') ?? _usage('Invalid --port.');
  final fingerprint =
      options['fingerprint']?.toLowerCase() ?? _usage('Missing --fingerprint.');
  final image = File(options['file'] ?? _usage('Missing --file.'));
  if (!image.existsSync()) {
    _usage('Image file does not exist.');
  }
  if (!RegExp(r'^[0-9a-f]{64}$').hasMatch(fingerprint)) {
    _usage('Fingerprint must be 64 lowercase hexadecimal characters.');
  }

  final result = await const TlsProbeClient().uploadFile(
    host: host,
    port: port,
    certificateSha256: fingerprint,
    image: image,
  );
  stdout.writeln('Pinned TLS hello: ${result.helloBody}');
  stdout.writeln('Streamed image upload: ${result.uploadBody}');
}
