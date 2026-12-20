import 'package:flutter/material.dart';

abstract final class AppErrorBoundary {
  static Widget buildFallback(FlutterErrorDetails details) {
    return const ColoredBox(
      color: Color(0xFF101218),
      child: Directionality(
        textDirection: TextDirection.ltr,
        child: Center(
          child: Padding(
            padding: EdgeInsets.all(24),
            child: Text(
              'SwiperApp could not display this screen.',
              style: TextStyle(color: Colors.white, fontSize: 18),
              textAlign: TextAlign.center,
            ),
          ),
        ),
      ),
    );
  }
}
