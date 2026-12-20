enum AppLogLevel { debug, warning }

/// Composition root for process-wide dependencies.
///
/// Concrete repositories and platform adapters are added here as their tasks
/// are implemented; feature and domain code must depend on interfaces.
final class AppDependencies {
  const AppDependencies({required this.logLevel});

  final AppLogLevel logLevel;
}
