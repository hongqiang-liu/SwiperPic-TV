import 'dart:developer' as developer;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import 'app/app_dependencies.dart';
import 'app/app_error_boundary.dart';
import 'app/swiper_app.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();

  FlutterError.onError = (details) {
    developer.log(
      'Unhandled Flutter framework error',
      name: 'swiper_controller',
      error: details.exception,
      stackTrace: details.stack,
      level: 1000,
    );
  };
  PlatformDispatcher.instance.onError = (error, stackTrace) {
    developer.log(
      'Unhandled asynchronous error',
      name: 'swiper_controller',
      error: error,
      stackTrace: stackTrace,
      level: 1000,
    );
    return true;
  };
  ErrorWidget.builder = AppErrorBoundary.buildFallback;

  runApp(
    SwiperApp(
      dependencies: AppDependencies(
        logLevel: kReleaseMode ? AppLogLevel.warning : AppLogLevel.debug,
      ),
    ),
  );
}
