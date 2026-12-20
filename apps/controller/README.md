# SwiperApp Controller

Flutter controller targeting Android API 24+ and Windows 10/11 x64. UI, domain, protocol, and publishing code are shared; platform-specific file, discovery, credential, and lifecycle features are isolated behind interfaces.

```powershell
flutter pub get
dart format --output=none --set-exit-if-changed lib test
flutter analyze
flutter test
flutter build apk --debug --target-platform android-arm,android-arm64
flutter build windows --debug
```

Debug output must not include access secrets, pairing codes, full signatures, user image content, or user file paths.
