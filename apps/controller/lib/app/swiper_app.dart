import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../features/home/controller_home_page.dart';
import '../features/update/update_service.dart';
import '../platform/controller_platform.dart';
import 'app_dependencies.dart';

class SwiperApp extends StatefulWidget {
  const SwiperApp({
    required this.dependencies,
    this.platform,
    this.updateChecker,
    super.key,
  });

  final AppDependencies dependencies;
  final ControllerPlatform? platform;
  final UpdateChecker? updateChecker;

  @override
  State<SwiperApp> createState() => _SwiperAppState();
}

class _SwiperAppState extends State<SwiperApp> with WidgetsBindingObserver {
  ThemeMode _themeMode = ThemeMode.light;
  bool _hasManualThemeOverride = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _themeMode = _readSystemThemeOrLight();
  }

  @override
  void didChangePlatformBrightness() {
    if (_hasManualThemeOverride) return;
    setState(() => _themeMode = _readSystemThemeOrLight());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  ThemeMode _readSystemThemeOrLight() {
    try {
      return WidgetsBinding.instance.platformDispatcher.platformBrightness ==
              Brightness.dark
          ? ThemeMode.dark
          : ThemeMode.light;
    } catch (_) {
      return ThemeMode.light;
    }
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'TV轮播图',
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF4DA3FF),
          brightness: Brightness.light,
        ),
        useMaterial3: true,
      ),
      darkTheme: ThemeData(
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF4DA3FF),
          brightness: Brightness.dark,
        ),
        scaffoldBackgroundColor: const Color(0xFF101218),
        useMaterial3: true,
      ),
      themeMode: _themeMode,
      home: _DoubleBackExitGuard(
        child: ControllerHomePage(
          logLevel: widget.dependencies.logLevel,
          themeMode: _themeMode,
          onToggleTheme: () {
            setState(() {
              _hasManualThemeOverride = true;
              _themeMode = _themeMode == ThemeMode.dark
                  ? ThemeMode.light
                  : ThemeMode.dark;
            });
          },
          platform: widget.platform,
          updateChecker: widget.updateChecker,
        ),
      ),
    );
  }
}

class _DoubleBackExitGuard extends StatefulWidget {
  const _DoubleBackExitGuard({required this.child});

  final Widget child;

  @override
  State<_DoubleBackExitGuard> createState() => _DoubleBackExitGuardState();
}

class _DoubleBackExitGuardState extends State<_DoubleBackExitGuard> {
  static const _exitWindow = Duration(seconds: 2);
  DateTime? _lastBackPressedAt;

  void _handleBack(bool didPop, Object? result) {
    if (didPop) return;
    final now = DateTime.now();
    final lastPressedAt = _lastBackPressedAt;
    if (lastPressedAt != null && now.difference(lastPressedAt) <= _exitWindow) {
      SystemNavigator.pop();
      return;
    }
    _lastBackPressedAt = now;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(const SnackBar(content: Text('再按一次返回键退出')));
  }

  @override
  Widget build(BuildContext context) {
    return PopScope<Object?>(
      canPop: false,
      onPopInvokedWithResult: _handleBack,
      child: widget.child,
    );
  }
}
