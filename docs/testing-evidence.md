# Evidencia de pruebas — Super IPTV 1.0.0

Fecha de ejecución: 16/12/2026. Entorno: Linux x86_64, OpenJDK 17.0.21.1, Gradle 8.13, AGP 8.13.2, Kotlin 2.2.20, Android SDK Platform 36, Build-Tools 35.0.0. Emulador Android 14 (API 34) `aosp_atd` x86_64 **sin KVM (TCG por software)**: sus tiempos absolutos no representan a un dispositivo real.

Los logs completos están en `docs/evidence/`.

## 1. Tests JVM — 20/20

Comando: `./gradlew testDebugUnitTest` (resumen en `docs/evidence/unit-tests-summary.txt`).

| Clase | Tests | Resultado | Notas |
|---|---|---|---|
| `M3uParserTest` | 5 | ✅ | 8.000 canales parseados en **303 ms** (`BENCH m3u_8000_channels_ms=303`) |
| `XtreamParserTest` | 4 | ✅ | auth, categorías, live/VOD/series, episodios, `get_vod_info` |
| `XmltvParserTest` | 4 | ✅ | 6.000 programas parseados en **272 ms** (`BENCH xmltv_6000_programmes_ms=272`), gzip, alias, husos |
| `UrlUtilsTest` | 5 | ✅ | normalización, codificación, fallback `.m3u8`→`.ts` |
| `RobolectricUiSmokeTest` | 1 | ✅ | 10 capturas reales de móvil en `docs/screenshots/01..10` |
| `RobolectricTvSmokeTest` | 1 | ✅ | 5 capturas reales de TV en `docs/screenshots/11..15` |
| **Total** | **20** | **20/20** | 0 fallos, 0 errores, 0 omitidos |

Las capturas se generan con `@GraphicsMode(NATIVE)` dibujando el `decorView` real de cada Activity. Las imágenes remotas (logos/pósters) se cargan del backend demo local si está arrancado; si no, se usa el fallback de iniciales.

## 2. Tests instrumentados en Android 14 (API 34) — 12/12

Instalación y ejecución:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r \
  -e class 'com.superiptv.app.RepositoryTest,com.superiptv.app.RefreshManagerTest' \
  com.superiptv.app.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class com.superiptv.app.PlayerInstrumentationTest \
  com.superiptv.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

### 2.1 `RepositoryTest` + `RefreshManagerTest` — `OK (11 tests)`, 24,9 s

Log: `docs/evidence/instrumentation-repository-refresh.log`.

- **`RepositoryTest` (5/5)**
  - `providerCrudEncryptsPasswordAndPreservesItWhenEditing`: contraseña cifrada `v1:…` en SQLite, descifrado correcto y conservación al editar sin escribir nueva contraseña.
  - `m3uPlaylistRefreshPreservesFavoritesAndIds`: refresco con IDs locales y favoritos intactos, canal eliminado y categorías VOD actualizadas; incluye comprobación de categorías VOD (`Cine · 1`).
  - `xtreamParsingAndEpisodesSearchAndHistory`: VOD, serie, episodios con IDs y progreso preservados, búsqueda con `%` escapado (`Matrix 100%`), categoría sintética “Otras series”, recientes.
  - `epgImportMatchesAliasesComputesNowNextAndRollsBackOnError`: import gzip, alias `La 2 HD`→`LA2.ES`, now/next, ventana de programas, rollback ante XML inválido.
  - `deletingProviderCascadesEverything`: borrado en cascada de medios, EPG e historial.
- **`RefreshManagerTest` (6/6)**
  - `xtreamRefreshLoadsLiveVodSeriesAndEpg`: contra `MockWebServer` real; auth, 2 directos, 1 película, 1 serie, EPG (3 programas), `get_vod_info`, `get_series_info`, caducidad/conexiones, formato `m3u8`.
  - `wrongCredentialsSurfaceClearErrorAndKeepProvider`
  - `m3uUrlDiscoversHeaderEpgAndImportsIt`: detecta `url-tvg`, importa EPG, 2 directos + 1 película y categoría VOD `Cine`.
  - `localM3uFileRefreshesWithoutEpg`
  - `missingHttpResourceReturnsHttp404Error`
  - `m3uWithoutEpgCompletesWithoutNote`

### 2.2 `PlayerInstrumentationTest` — `OK (1 test)`, 210,0 s (TCG)

Log: `docs/evidence/instrumentation-player.log`. Extracto de logcat: `docs/evidence/player-logcat-excerpt.txt`. Peticiones reales recibidas por el backend demo: `docs/evidence/player-mock-server-requests.log`.

- Refresco Xtream real contra `http://10.0.2.2:8765` (API + XMLTV).
- **La 1 (HLS):** ExoPlayer solicitó `/live/demo/demo123/101.m3u8` y los segmentos `c101_000.ts`, `c101_001.ts`, `c101_002.ts`; la actividad alcanzó `contentDescription = "Reproduciendo: La 1"` (logcat: `PLAYER_E2E hls_state=Reproduciendo: La 1`, 12:55:09).
- **La 2 (fallback TS):** `/live/demo/demo123/102.m3u8` respondió 404 (4 intentos) y la app pasó automáticamente a `/live/demo/demo123/102.ts` (200, 206, 200); alcanzó `"Reproduciendo: La 2"` (logcat: `PLAYER_E2E ts_fallback_state=Reproduciendo: La 2`, 12:56:33).
- `TestRunner: run finished: 1 tests, 0 failed, 0 ignored`.

> Nota: durante el cierre de la primera `ActivityScenario` (teardown lento bajo TCG), el `SurfaceView` se liberó mientras ExoPlayer aún procesaba un mensaje, provocando `setSurface() is valid only at Executing states; currently at Released state`; la app lo absorbió con su reintento/fallback sin afectar al resultado (el estado READY de La 1 ya se había registrado antes). En hardware real el ciclo de vida del Surface es el estándar de Android.

## 3. Release APK

- `release/SuperIPTV-1.0.0.apk`: **2.826.871 bytes** (fichero), **2.531.118 bytes** (descarga estimada), versión `1.0.0` (1), `minSdk 23`, `targetSdk 36`.
- Firma: `apksigner verify --verbose` → `Verifies`, v1=true, v2=true. Certificado `CN=Super IPTV` (keystore `release/superiptv-release.jks`, alias `superiptv`; credenciales en `keystore.properties`).
- Instalada en el emulador API 34: `adb install -r` → `Success`; arranque en frío `am start -W -S` → `Status: ok`, `TotalTime: 8284 ms` (TCG), log `Displayed com.superiptv.app/.ui.MainActivity for user 0: +8s284ms`, sin `FATAL EXCEPTION`; el dump de UI contiene `onboardingXtream` y el onboarding de la app release.
- Lint: `./gradlew lintDebug` → 0 errores (457 avisos, principalmente textos en español hardcodeados, sugerencias KTX y RTL; no bloquean la build).

## 4. Limitaciones de la verificación

- No se dispone de acceso físico a la Haier H32K702FG ni a un Xiaomi TV Box desde este entorno; no se han medido FPS, temperatura ni consumo de RAM en esos equipos.
- El emulador se ejecutó con emulación por software (sin KVM) porque el usuario del entorno no pertenece al grupo `kvm`; los tiempos de arranque/transición son órdenes de magnitud peores que en hardware real.
- La pantalla del emulador ATD no produce capturas (`screencap` devuelve negro), por lo que la verificación visual se hizo con el render nativo de Robolectric y la funcional de UI con `uiautomator`.
