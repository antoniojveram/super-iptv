# Super IPTV

Reproductor IPTV **nativo para Android** pensado para Android TV, Xiaomi TV Box y móvil. Reproduce listas **M3U/M3U8** (URL o archivo) y cuentas **Xtream Codes**, con guía **EPG XMLTV**, películas, series, favoritos, búsqueda y un reproductor Media3 (ExoPlayer) optimizado para dispositivos con poca RAM.

- **Versión:** 1.0.0 (versionCode 1)
- **Repositorio:** privado en GitHub — [`antoniojveram/super-iptv`](https://github.com/antoniojveram/super-iptv)
- **APK firmada:** [`release/SuperIPTV-1.0.0.apk`](release/SuperIPTV-1.0.0.apk) — 2,70 MiB (2.826.871 bytes)
- **Requisitos:** Android 6.0+ (API 23). Sin Google Play Services, sin anuncios, sin registro, sin trackers.
- **Contenido:** la app no incluye canales ni listas. Tú aportas tu M3U o tus credenciales.

---

## 1. Inspiración: cómo lo hacen las mejores apps

Se investigaron las aplicaciones de referencia en 2026 (TiviMate, OTT Navigator, Sparkle TV, IPTV Smarters, Televizo, iMPlayer) y se extrajeron las funciones que realmente usa la gente, descartando lo que las vuelve pesadas (WebView, React Native, hilos de recomendaciones, telemetría, animaciones largas).

| Idea de las mejores apps | Cómo se ha llevado a Super IPTV |
|---|---|
| Guía EPG en parrilla horizontal con zoom y “Ahora” (TiviMate / OTT Navigator) | `EpgGuideView`: timeline dibujado en `Canvas`, 18 h, zoom, línea de “ahora”, selección con D-pad, detalle de programa y botón “Ver canal”. Solo dibuja filas visibles. |
| Mando a distancia como ciudadano de primera (TiviMate / Sparkle) | Navegación con rail lateral en TV, foco visible, zapping con ↑/↓, panel de canales lateral, botones con foco resaltado, lista de categorías y guía navegables sin táctil. |
| Login Xtream + VOD + series (Smarters / IBO / Sparkle) | Alta de cuenta Xtream, carga de directos, películas, series, metadatos enriquecidos con `get_vod_info` y episodios bajo demanda con `get_series_info`. |
| M3U por URL y por archivo, con `url-tvg` (OTT Navigator / Televizo) | Parser M3U propio con atributos, `#EXTGRP`, `#EXTVLCOPT` (User-Agent/Referer), cabeceras `url|Header=...`, detección de VOD y EPG automática desde `url-tvg`/`x-tvg-url`. |
| Favoritos, recientes y búsqueda rápida | ★ Favoritos y Recientes como categorías fijas; favoritos preservados entre actualizaciones; búsqueda instantánea con filtros TV / Películas / Series. |
| Perfiles de búfer y ajustes de red (OTT Navigator) | Perfiles Ahorro / Equilibrado / Amplio; User-Agent global y por lista; timeouts y reintentos; fallback automático `.m3u8` → `.ts`. |
| Picture-in-Picture y reanudación (apps móviles) | PiP en Android 8+ (móvil/tablet), reanudación de películas/episodios desde el último punto y reanudación del último canal. |

**Lo que se evita a propósito:** vistas WebView, frameworks multiplataforma, carga de imágenes con librerías pesadas, bases de datos ORM con reflexión, servicios en segundo plano permanentes, animaciones > 150 ms y dependencias de Google Play Services. El resultado es una app de **2,70 MiB** con arranque ligero y sin procesos residentes.

---

## 2. Funciones

### Listas y perfiles
- **Xtream Codes:** servidor/URL + usuario + contraseña. Normaliza automáticamente URLs del tipo `http://host:8080/player_api.php?...` o `.../get.php?...`.
- **M3U por URL** y **archivo M3U/M3U8 local** (se copia al almacenamiento interno de la app).
- **Múltiples perfiles** con selector rápido en la barra superior; editar, actualizar y eliminar desde Ajustes.
- **Actualización atómica** en una transacción SQLite: si falla la red, la lista anterior permanece intacta.
- **Favoritos e historial preservados** al actualizar: los IDs locales de canales existentes se mantienen (clave estable por `tvg-id`+grupo o nombre+grupo en M3U; IDs del servidor en Xtream).
- **EPG:** automática en Xtream (`/xmltv.php`), desde `url-tvg` de la cabecera M3U o URL XMLTV personalizada. Soporta `.xml` y `.xml.gz`, zonas horarias y emparejamiento por `tvg-id` o por nombre normalizado (`La 2 HD` ↔ `La 2`).
- **Mensajes claros:** credenciales incorrectas, cuenta caducada, HTTP 404/429/5xx, sin conexión, guía vacía, etc.
- **Datos de cuenta Xtream:** caducidad, conexiones máximas/activas y formatos permitidos (`m3u8`, `ts`).

### Televisión en directo
- Rejilla adaptativa: 2 columnas en móvil, 3–5 en tablet/TV según ancho; tarjetas con logo, número, nombre, favorito y programa en curso.
- Chips de categoría con contadores: **Todos**, **★ Favoritos**, **Recientes** y categorías del proveedor.
- Mantén pulsado OK sobre un canal para marcar/desmarcar favorito (o usa el botón ★ del reproductor).
- Actualización del “ahora” cada 30 s sin recargar la lista.

### Guía EPG
- Parrilla horizontal de 18 horas (± desde “Ahora”), etiquetas de hora, líneas de media hora, bloques de programa con título y horario, progreso del programa en curso y línea roja de tiempo actual.
- Zoom − / +, botón **Ahora**, selección de programa con panel inferior (título, horario, descripción) y **Ver canal**.
- En TV: ←/→ cambia de programa, ↑/↓ de canal, OK reproduce; al llegar al extremo izquierdo el foco puede salir al menú lateral.
- Táctil: arrastrar con inercia, tocar programa para seleccionar, tocar canal para reproducir.

### Películas y series
- Pestañas **Películas** / **Series**, filtro por categorías con contadores y rejilla de carátulas 2:3.
- Ficha con póster, nota, año, género, duración y sinopsis (se completa bajo demanda con `get_vod_info` si la lista no la trae).
- Series: pestañas de temporada y episodios; los episodios se cargan bajo demanda con `get_series_info` y se guardan en caché local.
- Botón **Continuar desde mm:ss** si hay progreso guardado.

### Búsqueda
- Búsqueda instantánea (debounce 230 ms) en canales, películas y series, con filtros **Todo / TV / Películas / Series**.
- Escapa comodines de SQL (`%`, `_`) para que buscar “100%” funcione.

### Reproductor
- **Media3 ExoPlayer** con HLS, DASH, MP4/MKV progresivo y MPEG-TS.
- **Fallback de fuentes en directo:** si el proveedor anuncia `m3u8` y `ts`, intenta primero `m3u8` y, si falla, prueba `.ts` (y viceversa). Hasta 6 intentos con espera progresiva antes de mostrar el error final.
- **Perfiles de búfer:** Ahorro (8–20 s), Equilibrado (15–45 s), Amplio (30–90 s), priorizando tiempo sobre tamaño.
- **Renderizado:** `SurfaceView` (menos memoria que TextureView), sin `PlayerControlView` (controles propios mínimos), `DefaultRenderersFactory` con fallback de decodificadores.
- **Controles:** Canales, Favorito, Play/Pausa, Aspecto (Ajuste / Rellenar / Estirar), Audio, Subtítulos, Miniatura (PiP).
- **Panel de canales lateral** con búsqueda local, canal actual resaltado y foco directo en el canal en emisión.
- **VOD:** barra de progreso, −10 s / +10 s, reanudación automática, guardado cada 5 s y al salir, y opción “Repetir” al terminar.
- **Mando a distancia:** con controles ocultos, ↑/↓ cambia de canal, ←/→ avanza/retrocede 10 s en VOD, OK muestra controles, botones multimedia funcionan; Back oculta controles, cierra el panel o sale.
- **Ciclo de vida:** pausa al salir (salvo PiP) y reanuda al volver si estaba reproduciendo; mantiene la pantalla encendida; audio con foco y “becoming noisy”.
- **PiP** (Android 8+): entra al pulsar Inicio si está activado en Ajustes o con el botón Miniatura.
- **Errores humanos:** HTTP 401/403 (cuenta/conexiones), 404, 429, 5xx, timeout, DNS, SSL, códec no compatible.

### Ajustes
- Perfil de búfer, descarga de EPG al actualizar, actualización automática al abrir (listas con > 24 h), reanudar último canal, PiP, mostrar número de canal, User-Agent global, tamaño y borrado de caché de imágenes.
- Gestión completa de listas: añadir M3U URL / Xtream / Archivo, editar, usar, actualizar y eliminar.

---

## 3. Capturas

Todas las capturas de `docs/screenshots/` están generadas por los tests Robolectric con los layouts reales (móvil 411×891 dp @ xxhdpi y TV 960×540 dp).

| Móvil | | |
|---|---|---|
| ![Onboarding](docs/screenshots/01_onboarding_phone.png) | ![Añadir lista](docs/screenshots/02_provider_edit_m3u.png) | ![Televisión](docs/screenshots/03_live_phone.png) |
| Onboarding | Alta de lista | Televisión en directo |
| ![Guía EPG](docs/screenshots/04_guide_phone.png) | ![Películas](docs/screenshots/05_catalog_movies_phone.png) | ![Series](docs/screenshots/06_catalog_series_phone.png) |
| Guía EPG | Catálogo · Películas | Catálogo · Series |
| ![Buscar](docs/screenshots/07_search_phone.png) | ![Ajustes](docs/screenshots/08_settings_phone.png) | ![Detalle película](docs/screenshots/09_movie_detail_phone.png) |
| Búsqueda | Ajustes | Detalle de película |
| ![Detalle serie](docs/screenshots/10_series_detail_phone.png) | ![Onboarding TV](docs/screenshots/15_onboarding_tv.png) | ![Televisión TV](docs/screenshots/11_live_tv.png) |
| Detalle de serie | Onboarding en TV | Televisión en TV (rail lateral) |

| Guía en TV | Catálogo en TV | Ajustes en TV |
|---|---|---|
| ![Guía TV](docs/screenshots/12_guide_tv.png) | ![Catálogo TV](docs/screenshots/13_catalog_tv.png) | ![Ajustes TV](docs/screenshots/14_settings_tv.png) |

---

## 4. Rendimiento: decisiones y medidas

### Decisiones de arquitectura
1. **100 % nativo:** Kotlin + Views/XML + RecyclerView + Media3. Sin Compose, sin React Native, sin WebView, sin Dagger/Hilt, sin Gson/Moshi, sin Room, sin Glide/Coil. Dependencias principales: `core-ktx`, `activity-ktx`, `fragment-ktx`, `lifecycle-runtime-ktx`, `recyclerview`, `coroutines`, `okhttp` y `media3` (ExoPlayer + HLS + DASH + UI).
2. **APK pequeña:** R8 + `shrinkResources`. La release ocupa **2.826.871 bytes** (2,70 MiB; descarga estimada 2,53 MB), frente a decenas de MB de players basados en WebView. Menos código y recursos = menos I/O de arranque y menos presión de memoria.
3. **Base de datos afinada:** SQLite con WAL, claves foráneas `ON DELETE CASCADE` e índices por proveedor/kind/categoría, EPG por `(provider_id, epg_id, start)` y ventana temporal. Las actualizaciones usan `SQLiteStatement` compilados, `sync_token` y un mapa en memoria de IDs existentes; una sola transacción por lista.
4. **EPG en streaming:** `XmlPullParser` (sin DOM) con detección de gzip; inserción directa con statement compilado dentro de la transacción. Si el XML falla, rollback y se conserva la guía anterior.
5. **Listas ligeras en UI:** `RecyclerView` con IDs estables, `itemAnimator = null`, caché de vistas y payloads para refrescar solo el texto “ahora” cada 30 s. Las categorías horizontales no recrean la pantalla.
6. **Guía EPG en Canvas:** `EpgGuideView` no crea una vista por programa; dibuja solo las filas visibles y los bloques que solapan la ventana horizontal. Escape de texto con `TextUtils.ellipsize` y pinturas reutilizadas.
7. **Imágenes sin librería:** `ImageLoader` propio con `LruCache` limitada por bytes (máx. 20 MB, 1/8 del heap como máximo), caché en disco por SHA-1, máximo 6 descargas concurrentes (no compiten con el vídeo), decodificación con `inSampleSize`, `ARGB_8888` solo para logos y `RGB_565` para pósters, cancelación de trabajos al reciclar vistas y fallback de iniciales coloreadas.
8. **Reproductor:** `SurfaceView`, sin `PlayerControlView`, `DefaultLoadControl` ajustado por perfil, `DefaultHttpDataSource` con timeouts cortos, petición de EPG solo para el canal actual, guardado de progreso cada 5 s (no cada segundo), `ImageLoader` acotado y sin animaciones en el vídeo.
9. **Seguridad:** las contraseñas de proveedores se cifran en reposo con AES-256-GCM y una clave maestra generada en Android Keystore (`Crypto.kt`). Nunca se guardan en texto plano en SQLite.
10. **Sin procesos residentes:** no hay servicios en primer plano ni receptores de arranque; la actualización automática solo se dispara al abrir la app y solo si la lista tiene más de 24 h.

### Medidas obtenidas
| Medida | Resultado | Cómo se obtuvo |
|---|---|---|
| Tamaño APK release firmada | **2.826.871 bytes** (2,70 MiB; descarga 2,53 MB) | `apkanalyzer apk file-size` / `download-size` |
| Métodos / DEX | 3 DEX, sin librerías nativas | `apkanalyzer files list` |
| Parseo M3U con 8.000 canales | **303 ms** | `M3uParserTest.parsesLargePlaylistQuickly` (JVM, `./gradlew testDebugUnitTest`) |
| Parseo XMLTV con 6.000 programas | **272 ms** | `XmltvParserTest.parsesLargeGuideEfficiently` (JVM) |
| Tests JVM | **20/20** (18 unitarios + 2 Robolectric UI) | `./gradlew testDebugUnitTest` |
| Tests instrumentados en Android 14 (API 34) | **12/12** — Repository 5, RefreshManager 6, Player E2E 1 | `am instrument` sobre emulador API 34 (ver §7) |
| Lint | 0 errores (457 avisos: textos en español hardcodeados, KTX, RTL) | `./gradlew lintDebug` |

> Nota honesta sobre rendimiento: las medidas de parseo son de JVM de escritorio y las pruebas instrumentadas se ejecutaron en un emulador x86_64 **sin aceleración KVM (TCG por software)**, donde el arranque de la app tarda ~50 s y no representa a un dispositivo real. No se ha podido medir FPS/tiempo de arranque en la Haier H32K702FG (1 GB) ni en un Xiaomi TV Box físico desde este entorno; las decisiones de diseño anteriores están orientadas a ese hardware y las pruebas funcionales/estáticas sí están verificadas.

---

## 5. Arquitectura

```
app/src/main/java/com/superiptv/app/
├── SuperIptvApp.kt, AppGraph.kt        Arranque y grafo de dependencias manual (sin DI)
├── core/                               Lógica pura, testeable en JVM
│   ├── Models.kt                       Provider, Category, MediaItem, EpgProgram, ParsedPlaylist…
│   ├── M3uParser.kt                    Parser M3U/M3U8 streaming + IDs estables FNV-1a
│   ├── XtreamParser.kt                 Auth, categorías, live, VOD, series, episodios, get_vod_info
│   ├── XmltvParser.kt                  XMLTV streaming con gzip, husos horarios y alias
│   ├── UrlUtils.kt                     Normalización de servidor y URLs Xtream/streams/fallback
│   └── Fmt.kt                          Fechas, duraciones, normalización de nombres, escape LIKE
├── data/
│   ├── AppDatabase.kt                  SQLiteOpenHelper, esquema v1, WAL, FK, índices
│   ├── IptvRepository.kt               Todo el acceso SQL (suspend, Dispatchers.IO, statements)
│   ├── RefreshManager.kt               Descarga Xtream/M3U/EPG, estados, reintentos, API bajo demanda
│   ├── ImageLoader.kt                  Caché de imágenes en memoria + disco + red acotada
│   ├── Crypto.kt                       AES-256-GCM con Android Keystore
│   └── Prefs.kt                        Ajustes en SharedPreferences
└── ui/
    ├── MainActivity.kt                 Shell adaptativo (rail TV / barra inferior móvil), onboarding
    ├── LiveFragment.kt                 Rejilla de canales, categorías, favoritos, recientes
    ├── EpgGuideView.kt                 Guía EPG en Canvas
    ├── GuideFragment.kt                Pantalla de guía + panel de programa
    ├── CatalogFragment.kt              Películas / series con filtros
    ├── MediaDetailActivity.kt          Ficha de película/serie y episodios
    ├── SearchFragment.kt               Búsqueda instantánea
    ├── SettingsFragment.kt             Gestión de listas y preferencias
    ├── ProviderEditActivity.kt         Alta/edición M3U URL, Xtream o archivo
    ├── PlayerActivity.kt               Reproductor Media3, overlays, panel, PiP, fallback
    ├── RemoteImageView.kt              Vista de imágenes con clip redondeado y fallback
    ├── Adapters.kt                     Adaptadores ligeros con IDs estables y payloads
    └── Ui.kt / FragmentExt.kt          Utilidades de UI, estados vacíos, insets, observers
```

### Flujo de datos
1. `AppGraph` inicializa `Prefs`, `AppDatabase`, `IptvRepository`, `RefreshManager` y dos flujos: `providers` y `activeProviderId`.
2. Al guardar una lista, `ProviderEditActivity` inserta/actualiza el proveedor, lo activa si es nueva y lanza `RefreshManager.refresh(id, includeEpg)`.
3. `RefreshManager` publica `RefreshState` (etapa, nota, error) que la UI observa; al terminar llama a `notifyLibraryChanged()` e incrementa `libraryVersion`.
4. Los fragments observan `combine(activeProviderId, libraryVersion)` y recargan desde SQLite en `Dispatchers.IO`.
5. El reproductor construye las URLs de streaming con `UrlUtils` y las fuentes de respaldo; ExoPlayer se inicializa una sola vez por actividad.

### Esquema SQLite (v1)
- `providers`: credenciales (contraseña cifrada), EPG, User-Agent, caducidad Xtream, formatos.
- `categories`: por proveedor y tipo (`LIVE`/`VOD`/`SERIES`), con `sync_token`.
- `media`: canales, películas, series y episodios (`kind`), con `favorite`, `epg_id`, `stream_id`, `stream_url`… Índice único `(provider_id, kind, remote_id)` para conservar IDs y favoritos.
- `epg`: programas por `epg_id` y proveedor con ventana temporal indexada.
- `history`: último visionado y posición de VOD; se borra en cascada con el medio/proveedor.

---

## 6. Instalación y compilación

### Instalar la APK
Copia [`release/SuperIPTV-1.0.0.apk`](release/SuperIPTV-1.0.0.apk) al dispositivo o instálala por ADB:

```bash
adb install -r release/SuperIPTV-1.0.0.apk
```

- **Android TV / Xiaomi TV Box:** activa “Orígenes desconocidos” o usa “Enviar archivos” / Downloader / ADB. La app aparece en el lanzador de Android TV con banner (`LEANBACK_LAUNCHER`).
- **Móvil:** permite instalar apps desconocidas y abre el APK.
- Firma release: la APK se firmó con `release/superiptv-release.jks` (alias `superiptv`). El keystore y `keystore.properties` **no se suben al repositorio** por seguridad; están solo en la copia local del proyecto. **Guarda una copia de ambos**: sin esa clave no se podrán publicar actualizaciones que instalen sobre la versión actual. En otra máquina, crea `keystore.properties` a partir de `keystore.properties.example` y coloca el `.jks` en `release/`.

### Compilar desde código
Requisitos: JDK 17, Android SDK Platform 36 y Build-Tools 35+.

```bash
export JAVA_HOME=/ruta/a/jdk17
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # firmada si existe keystore.properties
./gradlew testDebugUnitTest      # tests JVM + Robolectric (genera docs/screenshots)
./gradlew lintDebug
```

Dependencias principales: AndroidX Core/Activity/Fragment/Lifecycle/RecyclerView, Kotlin Coroutines 1.10.2, OkHttp 4.12.0, Media3 1.11.1, desugaring `java.time`; pruebas: JUnit, MockWebServer, Robolectric 4.14.1 y AndroidX Test.

---

## 7. Pruebas y verificación

### 7.1 Tests JVM (`./gradlew testDebugUnitTest`) — 20/20
- `M3uParserTest` (5): cabeceras `url-tvg`, atributos con comas, `#EXTGRP`, `#EXTVLCOPT`, cabeceras `url|Header`, VOD por extensión, IDs estables al reordenar y duplicados, lista de 8.000 canales (benchmark 303 ms).
- `XtreamParserTest` (4): auth válida/inválida, categorías, live, VOD, series, episodios con temporadas, `get_vod_info`, campos nulos.
- `XmltvParserTest` (4): husos horarios, alias, gzip, 6.000 programas (benchmark 272 ms), helpers de formato.
- `UrlUtilsTest` (5): normalización de servidor, codificación de usuario/contraseña, URLs de live/VOD/episodios/XMLTV, fallback `.m3u8`→`.ts`, elección de formato.
- `RobolectricUiSmokeTest` (1): infla y renderiza onboarding, formulario, TV en directo, guía, catálogo, búsqueda, ajustes, detalle de película y de serie (10 capturas).
- `RobolectricTvSmokeTest` (1): layout TV 960×540 dp con rail lateral, guía, catálogo y ajustes (5 capturas).

### 7.2 Tests instrumentados en emulador Android 14 (API 34)
Ejecutados con Gradle/ADB sobre una imagen `aosp_atd` x86_64 (sin KVM, TCG):

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.superiptv.app.RepositoryTest,com.superiptv.app.RefreshManagerTest \
  com.superiptv.app.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class com.superiptv.app.PlayerInstrumentationTest \
  com.superiptv.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

- `RepositoryTest` (5): CRUD y cifrado de contraseña, refresco M3U conservando IDs/favoritos/categorías, parseo Xtream + episodios + búsqueda con `%` + historial, importación EPG con alias/gzip/now-next/rollback, borrado en cascada.
- `RefreshManagerTest` (6): flujo Xtream completo contra `MockWebServer` (auth, live/VOD/series, EPG, `get_vod_info`, `get_series_info`), credenciales incorrectas, M3U URL con EPG descubierta en cabecera, archivo M3U local, HTTP 404, M3U sin EPG.
- `PlayerInstrumentationTest` (1): contra el backend demo (`scripts/mock_iptv_server.py`), refresca Xtream por HTTP real, abre `PlayerActivity` y espera a que ExoPlayer alcance `STATE_READY` para **La 1** (HLS `.m3u8`) y para **La 2** (`.m3u8` devuelve 404 → fallback automático a `.ts`).

Resultados de la última ejecución: ver [`docs/testing-evidence.md`](docs/testing-evidence.md).

### 7.3 Backend demo local
Para probar sin una lista real se incluye un servidor de pruebas y generador de medios sintéticos (patrones de color + tono, H.264/AAC):

```bash
# 1) Medios de prueba (requiere ffmpeg con libx264/aac y Python 3 + Pillow)
FFMPEG_BIN=/ruta/a/ffmpeg ./scripts/generate_demo_media.sh
# 2) Servidor demo (Xtream + M3U + XMLTV + HLS + MP4 con soporte de Range)
python3 scripts/mock_iptv_server.py --port 8765 --media /tmp/iptv_media \
  --public-base http://10.0.2.2:8765
```

- **Emulador Android:** servidor `http://10.0.2.2:8765`, usuario `demo`, contraseña `demo123`. M3U: `http://10.0.2.2:8765/list.m3u`.
- **Dispositivo físico:** usa la IP LAN del PC en `--public-base` y en la app.
- Canales: La 1 (HLS), La 2 (fallback `.ts`), Deportes 1, Cine 24h, Noticias 24, Música TV; 6 películas, 4 series con episodios, EPG horaria dinámica.
- El script también se usó para cargar las imágenes de las capturas.

---

## 8. Limitaciones conocidas y próximos pasos

- **No implementado todavía:** grabación (DVR), multiview, catch-up/archivo Xtream (`tv_archive`), timeshift, descarga offline, perfiles infantiles/PIN, recordatorios de EPG, backup/exportación entre dispositivos, reproductor externo opcional, multicast UDP/RTSP/RTMP.
- **EPG:** ventana fija de 18 h alrededor de “Ahora”; canales sin `tvg-id` dependen del emparejamiento por nombre; si el proveedor no ofrece XMLTV no hay guía.
- **M3U:** los VOD se detectan por extensión de archivo (`.mp4`, `.mkv`, etc.); M3U sin extensiones o con series empaquetadas no se clasifican como catálogo (Xtream sí).
- **VOD bajo demanda:** la sinopsis se completa al abrir la ficha si el proveedor soporta `get_vod_info`; algunos paneles no devuelven todos los metadatos.
- **Probado en:** JVM (tests + render off-screen) y emulador Android 14 API 34 sin aceleración. No se ha probado en hardware físico (Haier H32K702FG / Xiaomi TV Box) desde este entorno; el diseño y los perfiles de memoria están orientados a equipos de 1 GB.
- **Mejoras futuras sugeridas:** recordatorios y búsqueda en EPG, catch-up, timeshift en directo, descarga de VOD, perfiles/PIN, exportación/importación de ajustes, sincronización de progreso, selector de códec software/hardware por canal.

---

## 9. Aviso legal y privacidad

- Super IPTV **no incluye, aloja ni distribuye canales, listas ni credenciales**. El usuario es responsable de usar únicamente contenido y servicios a los que tenga derecho de acceso.
- No hay analítica, publicidad, cuentas ni envío de datos a servidores del desarrollador. La app solo se conecta a las URLs de lista, EPG y streaming que el usuario configura.
- Las contraseñas se cifran con Android Keystore. El APK permite tráfico HTTP porque muchos proveedores IPTV legítimos lo usan; se recomienda HTTPS cuando el proveedor lo soporte.
