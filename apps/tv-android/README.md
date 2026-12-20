# Swiper TV

Native Android TV receiver and player. The project intentionally uses platform `Activity`, XML, and View APIs so the base APK remains compatible with API 19 and does not depend on Google Play services.

```powershell
$env:JAVA_HOME = 'C:\Programs\Android\AndroidStudio\jbr'
.\gradlew.bat testDebugUnitTest assembleDebug
```

The Debug application id is `com.swiperapp.tv.debug`; Release uses `com.swiperapp.tv`. Debug logs may contain identifiers and error codes, but must never contain pairing codes, controller secrets, full signatures, or image content.
