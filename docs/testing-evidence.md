# Evidencia de pruebas — Super IPTV 1.1.0

Fecha de ejecución: 16–17/12/2026 (UTC). Entorno: Linux x86_64, OpenJDK 17.0.21.1, Gradle 8.13, AGP 8.13.2, Kotlin 2.2.20, Android SDK Platform 36, Build-Tools 35.0.0. Emulador Android 14 (API 34) `aosp_atd` x86_64 **sin KVM (TCG por software)**: sus tiempos absolutos no representan a un dispositivo real.

Los logs completos están en `docs/evidence/`; la evidencia específica de paneles masivos está en [`mega-panel-integration.txt`](evidence/mega-panel-integration.txt).

## 1. Tests JVM — 29/29 (+2 de integración opcional)

Comando: `./gradlew testDebugUnitTest` (resumen en `docs/evidence/unit-tests-summary.txt`).

| Clase | Tests | Resultado | Notas |
|---|---|---|---|
| `JsonArrayStreamTest` | 5 | ✅ | Streaming de arrays JSON anidados/escapes/BOM/errores; 20.000 objetos en **227 ms** |
| `M3uParserTest` | 7 | ✅ | 8.000 canales en **186 ms**, streaming incremental, clasificación LIVE/MOVIE/EPISODE (`/series/`), IDs estables |
| `XtreamParserTest` | 5 | ✅ | auth, categorías, live/VOD/series, episodios, `get_vod_info`, parsers de objeto individual |
| `XmltvParserTest` | 4 | ✅ | 6.000 programas en **232 ms**, gzip, alias, husos horarios |
| `UrlUtilsTest` | 5 | ✅ | normalización, codificación, fallback `.m3u8`→`.ts` |
| `RobolectricUiSmokeTest` | 1 | ✅ | 10 capturas reales de móvil en `docs/screenshots/01..10` |
| `RobolectricTvSmokeTest` | 1 | ✅ | 5 capturas reales de TV en `docs/screenshots/11..15` |
| `RobolectricPagingTest` | 1 | ✅ | 2.600 canales + 1.500 películas: Live 120→240 al hacer scroll, Catálogo 100→200, guía limitada a 300 filas |
| **Total ejecutado en CI** | **29** | **29/29** | 26 unitarios + 3 Robolectric UI; 0 fallos |
| `LiveMegaPanelTest` (opt-in) | 2 | ✅ con variables de entorno | Se omite si no se definen `SUPERIPTV_LIVE_*`; contra el panel real MEGAOTT y el M3U completo de 372 MiB |

### Integración real MEGAOTT (`LiveMegaPanelTest`)

Comandos:

```bash
SUPERIPTV_LIVE_XTREAM_URL=... SUPERIPTV_LIVE_USER=... SUPERIPTV_LIVE_PASS=... \
  ./gradlew testDebugUnitTest --tests 'com.superiptv.app.LiveMegaPanelTest.xtreamMegaPanelImportsProgressively'

SUPERIPTV_LIVE_M3U_FILE=/tmp/panel/m3u.m3u \
  ./gradlew testDebugUnitTest --tests 'com.superiptv.app.LiveMegaPanelTest.m3uMegaPlaylistImportsProgressively'
```

Resultados (JVM, SQLite nativo, red real para Xtream; archivo M3U completo descargado del panel):

```text
MEGA_XTREAM elapsed_ms=13789 first_data_ms=3210 notifications=3 live=28949 movies=164424 series=66133 db_bytes=88408064 state_note=Guía EPG omitida automáticamente por el tamaño del catálogo error=
MEGA_BENCH pages live_page_ms=18 movie_page_ms=51 epg_page_ms=8

MEGA_M3U elapsed_ms=20541 first_data_ms=448 notifications=4 live=28965 movies=164425 series=0 db_bytes=63885312 status=28965 canales · 164425 películas · 1.290.531 episodios de series omitidos en M3U (usa Xtream para series) · Guía EPG omitida automáticamente por el tamaño del catálogo error=
MEGA_BENCH pages live_page_ms=43 movie_page_ms=83 epg_page_ms=8 vod_categories_ms=49 vod_categories=177 live_categories=452
```

- **Antes (1.0.0):** el M3U fallaba con `OutOfMemoryError` con 512 MB de heap; el VOD de Xtream necesitaba ~405 MB solo para 164.424 películas y fallaba con 192 MB (heap de una TV de 1 GB).
- **Ahora (1.1.0):** importación en streaming con memoria plana; directos disponibles en **3,2 s** (Xtream) / **0,45 s** (M3U); importación completa en **13,8 s** / **20,5 s**; primeras páginas en 18–83 ms; consulta de 177 categorías VOD sobre 164.425 películas en **49 ms** (antes 6,1 s con subconsultas correlacionadas).
- El panel MEGAOTT empezó a reiniciar conexiones hacia la IP de pruebas tras varias descargas intensivas; las ejecuciones anteriores quedaron registradas en `docs/evidence/mega-panel-integration.txt`.

## 2. Tests instrumentados en Android 14 (API 34) — 15/15 (14/14 + Player 1/1)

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

Log: `docs/evidence/instrumentation-repository-refresh.log`, `docs/evidence/instrumentation-player.log`.

- **`RepositoryTest` (7/7)**
  - CRUD, cifrado de contraseña y conservación al editar.
  - Refresco M3U conservando IDs/favoritos/categorías (incluidas categorías VOD).
  - Xtream + episodios + búsqueda con `%` escapado + historial + categoría sintética.
  - Importación EPG con alias/gzip/now-next/rollback.
  - Borrado en cascada.
  - **Nuevo:** `PlaylistWriter` progresivo: sync interrumpido conserva la lista anterior y lo ya importado; el sync final elimina obsoletos y mantiene IDs/favoritos.
  - **Nuevo:** consultas paginadas (`limit`/`offset`) de 350 canales y 250 películas + `getNowNextForEpgIds` / `getProgramsForEpgIds` acotadas a los canales solicitados.
- **`RefreshManagerTest` (7/7)**
  - Flujo Xtream completo contra `MockWebServer` (live/VOD/series/EPG/`get_vod_info`/`get_series_info`).
  - Credenciales incorrectas, M3U URL con EPG descubierta, archivo M3U local, HTTP 404, M3U sin EPG.
  - **Nuevo:** M3U grande (1.200 directos + 5 películas + 700 episodios `/series/`): streaming por lotes, 1.200 canales + 5 películas, 700 episodios omitidos, ≥2 notificaciones progresivas y lectura paginada.
- **`PlayerInstrumentationTest` (1/1)**
  - Contra el backend demo por HTTP real; ExoPlayer alcanza `STATE_READY` en **La 1** (HLS) y en **La 2** (`.m3u8` 404 → fallback `.ts`).

## 3. Release APK 1.1.0

- `release/SuperIPTV-1.1.0.apk`: **2.836.347 bytes**, `versionCode 2`, `versionName 1.1.0`, `minSdk 23`, `targetSdk 36`.
- Firma: `apksigner verify --verbose` → `Verifies`, v1 + v2 (keystore local `release/superiptv-release.jks`, no incluido en Git).
- Lint: 0 errores; 460 avisos (textos en español hardcodeados, KTX, RTL).
- GitHub Actions `CI / Build & test` en `main`: **success**; CodeQL configurado y en verde.

## 4. Limitaciones de la verificación

- No se dispone de acceso físico a la Haier H32K702FG ni a un Xiaomi TV Box; las métricas de MEGAOTT son de JVM + SQLite nativo y las instrumentadas de un emulador sin KVM (TCG), cuyos tiempos de arranque no representan hardware real.
- El panel MEGAOTT dejó de aceptar conexiones desde la IP de pruebas tras las descargas masivas; la integración M3U puede repetirse con el archivo descargado.
- La pantalla del emulador ATD no produce capturas (`screencap` devuelve negro), por lo que la verificación visual se hizo con el render nativo de Robolectric y la funcional con `uiautomator`/tests.
