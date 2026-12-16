<p align="center">
  <img src="docs/brand/banner.png" alt="Super IPTV — Tu televisión, sin esperas." width="100%">
</p>

<p align="center">
  <a href="https://github.com/antoniojveram/super-iptv/actions/workflows/ci.yml"><img src="https://github.com/antoniojveram/super-iptv/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI"></a>
  <a href="https://github.com/antoniojveram/super-iptv/releases/latest"><img src="https://img.shields.io/github/v/release/antoniojveram/super-iptv?style=flat-square&label=release&color=2DD4BF" alt="Última release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/antoniojveram/super-iptv?style=flat-square&color=blue" alt="Licencia MIT"></a>
  <img src="https://img.shields.io/badge/Android-6.0%2B%20(API%2023%2B)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 6.0+">
  <img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.2">
  <img src="https://img.shields.io/badge/Media3-1.11.1-0EA5E9?style=flat-square" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/APK-2%2C71%20MiB-0F172A?style=flat-square" alt="APK 2,71 MiB">
  <a href="CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-bienvenidas-2DD4BF?style=flat-square" alt="PRs bienvenidas"></a>
</p>

<p align="center"><strong>Español</strong> · <a href="README.en.md">English</a></p>

> [!NOTE]
> **Reproductor IPTV nativo para Android TV, Xiaomi TV Box y móvil.** Listas M3U y cuentas Xtream Codes, guía EPG, películas y series con un reproductor Media3 (ExoPlayer) optimizado para equipos de 1 GB de RAM. **Carga progresiva real:** paneles de 250.000+ títulos y M3U de 372 MiB se importan en streaming, sin bloquear la interfaz. Sin anuncios, sin trackers y sin Google Play Services.

<p align="center">
  <img src="docs/screenshots/hero-phone.png" alt="Super IPTV en móvil: Televisión, Guía EPG, Catálogo y Ajustes" width="100%">
</p>

## Inicio rápido

| Descargar | Instalar | Probar sin cuenta real |
|---|---|---|
| **[SuperIPTV-1.1.0.apk](https://github.com/antoniojveram/super-iptv/releases/latest)** (2,71 MiB) | `adb install -r SuperIPTV-1.1.0.apk` | `python3 scripts/mock_iptv_server.py --public-base http://10.0.2.2:8765` |
| Android 6.0+ · TV, TV Box y móvil | O copia el APK al dispositivo y ábrelo | Servidor `http://10.0.2.2:8765` · usuario `demo` · contraseña `demo123` |

- **¿Tienes una lista M3U?** Elige **Lista M3U por URL** o **Importar archivo M3U** y pega la URL o elige el archivo.
- **¿Tienes Xtream Codes?** Elige **Conectar Xtream Codes** e introduce servidor, usuario y contraseña. La guía EPG se descubre automáticamente.
- **¿Solo quieres ver cómo funciona?** Arranca el backend demo (abajo) y entra con las credenciales demo.

## ¿Por qué Super IPTV?

| | |
|---|---|
| **Rápida de verdad** | 100 % nativa: Kotlin + Views/XML + Media3. Sin WebView, sin React Native, sin DI por reflexión, sin ORM. APK de **2,71 MiB** y arranque ligero. |
| **Hecha para paneles masivos** | Importación en streaming por lotes: **28.949 canales + 164.424 películas + 66.133 series** en ~14 s; M3U de **372 MiB / 1,48 M de entradas** en ~21 s. Los directos están disponibles en 3,2 s (Xtream) o 0,45 s (M3U) mientras el resto sigue cargando. |
| **Hecha para el mando** | Rail lateral en TV, foco visible, zapping con ↑/↓, panel de canales, guía EPG navegable con D-pad y botones con foco resaltado. |
| **Completa** | Xtream Codes + M3U URL/archivo, EPG XMLTV, favoritos, recientes, búsqueda instantánea, películas, series, episodios y reanudación. |
| **Reproductor robusto** | HLS, DASH, MP4/MKV y MPEG-TS; fallback automático `.m3u8` ↔ `.ts`; reconexión; perfiles de búfer; PiP; audio/subtítulos. |
| **Privada** | Sin anuncios, sin analítica, sin cuentas. Contraseñas cifradas con AES-256-GCM en Android Keystore. |
| **Verificada** | 29/29 tests JVM + Robolectric (+2 de integración opcional con el panel real) · 15/15 tests instrumentados en Android 14 · CI en GitHub Actions · lint sin errores. |

## Estado del proyecto

| | |
|---|---|
| **Versión estable** | `1.1.0` (16/12/2026) · [Notas de la release](https://github.com/antoniojveram/super-iptv/releases/tag/v1.1.0) · [CHANGELOG](CHANGELOG.md) |
| **APK release** | [`release/SuperIPTV-1.1.0.apk`](release/SuperIPTV-1.1.0.apk) — 2.836.347 bytes, firmada (v1 + v2) |
| **Compatibilidad** | `minSdk 23` (Android 6.0) · `targetSdk 36` · Android TV, Google TV, TV Box y móvil |
| **Stack** | Kotlin 2.2.20 · AGP 8.13.2 · Gradle 8.13 · Media3 1.11.1 · OkHttp 4.12.0 · SQLite nativo |
| **Licencia** | [MIT](LICENSE) |
| **Calidad** | [Evidencias de pruebas](docs/testing-evidence.md) · [Roadmap](docs/ROADMAP.md) · [Contribuir](CONTRIBUTING.md) · [Seguridad](SECURITY.md) |

## Capturas

<p align="center">
  <img src="docs/screenshots/hero-tv.png" alt="Super IPTV en Android TV: Televisión en directo, Guía EPG, Películas y series, Ajustes" width="100%">
</p>
<p align="center"><em>Android TV · 960×540 dp con rail lateral</em></p>

<details>
<summary><strong>Ver demostración animada y galería completa (15 capturas)</strong></summary>

<br>

<p align="center">
  <img src="docs/screenshots/demo.gif" alt="Demostración animada de Super IPTV en móvil" width="270">
</p>
<p align="center"><em>Demo animada: Televisión → Guía EPG → Catálogo → Detalle de serie → Ajustes</em></p>

### Móvil (411×891 dp @ xxhdpi)

| | | |
|---|---|---|
| <img src="docs/screenshots/01_onboarding_phone.png" width="260" alt="Onboarding"><br>Onboarding | <img src="docs/screenshots/02_provider_edit_m3u.png" width="260" alt="Añadir lista"><br>Alta de lista | <img src="docs/screenshots/03_live_phone.png" width="260" alt="Televisión en directo"><br>Televisión en directo |
| <img src="docs/screenshots/04_guide_phone.png" width="260" alt="Guía EPG"><br>Guía EPG | <img src="docs/screenshots/05_catalog_movies_phone.png" width="260" alt="Catálogo de películas"><br>Catálogo · Películas | <img src="docs/screenshots/06_catalog_series_phone.png" width="260" alt="Catálogo de series"><br>Catálogo · Series |
| <img src="docs/screenshots/07_search_phone.png" width="260" alt="Búsqueda"><br>Búsqueda instantánea | <img src="docs/screenshots/08_settings_phone.png" width="260" alt="Ajustes"><br>Ajustes y perfiles | <img src="docs/screenshots/09_movie_detail_phone.png" width="260" alt="Detalle de película"><br>Detalle de película |
| <img src="docs/screenshots/10_series_detail_phone.png" width="260" alt="Detalle de serie"><br>Detalle de serie | <img src="docs/screenshots/15_onboarding_tv.png" width="260" alt="Onboarding en TV"><br>Onboarding en TV | <img src="docs/screenshots/11_live_tv.png" width="260" alt="Televisión en TV"><br>Televisión en TV |

### Android TV (960×540 dp)

| | |
|---|---|
| <img src="docs/screenshots/12_guide_tv.png" width="420" alt="Guía EPG en TV"><br>Guía EPG con D-pad | <img src="docs/screenshots/13_catalog_tv.png" width="420" alt="Catálogo en TV"><br>Catálogo en TV |
| <img src="docs/screenshots/14_settings_tv.png" width="420" alt="Ajustes en TV"><br>Ajustes y listas | <img src="docs/brand/social-preview.png" width="420" alt="Identidad de Super IPTV"><br>Identidad visual |

</details>

---

## Funciones

### Listas y perfiles
- **Xtream Codes:** servidor/URL + usuario + contraseña. Normaliza automáticamente URLs del tipo `http://host:8080/player_api.php?...` o `.../get.php?...`.
- **M3U por URL** y **archivo M3U/M3U8 local** (se copia al almacenamiento interno de la app).
- **Múltiples perfiles** con selector rápido en la barra superior; editar, actualizar y eliminar desde Ajustes.
- **Importación progresiva en streaming:** Xtream se lee objeto a objeto (sin `JSONArray`/DOM) y M3U entrada a entrada; ambos se guardan en lotes de 500 filas mientras la interfaz sigue usable.
- **Favoritos e historial preservados** al actualizar: los IDs locales de canales existentes se mantienen (clave estable por `tvg-id` + grupo, o nombre + grupo en M3U; IDs del servidor en Xtream).
- **EPG:** automática en Xtream (`/xmltv.php`), desde `url-tvg` de la cabecera M3U o URL XMLTV personalizada. Soporta `.xml` y `.xml.gz`, husos horarios y emparejamiento por `tvg-id` o por nombre normalizado (`La 2 HD` ↔ `La 2`). En catálogos enormes (> 12.000 elementos) la descarga automática de EPG se omite para no saturar el dispositivo y se indica en el estado.
- **Mensajes claros:** credenciales incorrectas, cuenta caducada, HTTP 401/403/404/429/5xx, sin conexión, guía vacía, etc.
- **Datos de cuenta Xtream:** caducidad, conexiones máximas/activas y formatos permitidos (`m3u8`, `ts`).

### Televisión en directo
- Rejilla adaptativa: 2 columnas en móvil, 3–5 en tablet/TV según ancho; tarjetas con logo, número, nombre, favorito y programa en curso.
- **Carga paginada:** 120 canales por página; las siguientes páginas se consultan a SQLite al hacer scroll. Los contadores de categorías muestran el total real (p. ej. 28.949 canales) sin cargarlos todos en memoria.
- Chips de categoría con contadores: **Todos**, **★ Favoritos**, **Recientes** y categorías del proveedor.
- Mantén pulsado OK sobre un canal para marcar/desmarcar favorito (o usa el botón ★ del reproductor).
- Actualización del “ahora” cada 30 s sin recargar la lista.

### Guía EPG
- Parrilla horizontal de 18 horas, etiquetas de hora, líneas de media hora, bloques con título y horario, progreso del programa en curso y línea roja de tiempo actual.
- Zoom − / +, botón **Ahora**, panel inferior con título, horario, descripción y **Ver canal**.
- En TV: ←/→ cambia de programa, ↑/↓ de canal, OK reproduce; al llegar al extremo izquierdo el foco puede salir al menú lateral.
- La vista limita a **300 filas** y consulta solo la EPG de esos canales; con categorías grandes muestra “primeros 300 canales” y los chips permiten acotar.
- Táctil: arrastrar con inercia, tocar programa para seleccionar, tocar canal para reproducir.

### Películas y series
- Pestañas **Películas** / **Series**, filtro por categorías con contadores y rejilla de carátulas 2:3 con **paginación de 100 títulos** al hacer scroll (soporta catálogos de 164.000+ películas).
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
- **Panel de canales lateral** con búsqueda local, canal actual resaltado y foco directo en el canal en emisión. La cola se limita a 1.500 canales (en paneles enormes usa la categoría del canal actual) para no consumir RAM ni retrasar el inicio de la reproducción.
- **VOD:** barra de progreso, −10 s / +10 s, reanudación automática, guardado cada 5 s y al salir, y opción “Repetir” al terminar.
- **Mando a distancia:** con controles ocultos, ↑/↓ cambia de canal, ←/→ avanza/retrocede 10 s en VOD, OK muestra controles, botones multimedia funcionan; Back oculta controles, cierra el panel o sale.
- **Ciclo de vida:** pausa al salir (salvo PiP) y reanuda al volver si estaba reproduciendo; mantiene la pantalla encendida; audio con foco y “becoming noisy”.
- **PiP** (Android 8+): entra al pulsar Inicio si está activado en Ajustes o con el botón Miniatura.
- **Errores humanos:** HTTP 401/403 (cuenta/conexiones), 404, 429, 5xx, timeout, DNS, SSL, códec no compatible.

### Ajustes
- Perfil de búfer, descarga de EPG al actualizar, actualización automática al abrir (listas con > 24 h), reanudar último canal, PiP, mostrar número de canal, User-Agent global, tamaño y borrado de caché de imágenes.
- Gestión completa de listas: añadir M3U URL / Xtream / Archivo, editar, usar, actualizar y eliminar.

---

## Rendimiento y arquitectura

### Decisiones de diseño
1. **100 % nativo:** Kotlin + Views/XML + RecyclerView + Media3. Sin Compose, sin React Native, sin WebView, sin Dagger/Hilt, sin Gson/Moshi, sin Room, sin Glide/Coil. Dependencias principales: `core-ktx`, `activity-ktx`, `fragment-ktx`, `lifecycle-runtime-ktx`, `recyclerview`, `coroutines`, `okhttp` y `media3` (ExoPlayer + HLS + DASH + UI).
2. **APK pequeña:** R8 + `shrinkResources`. La release ocupa **2.836.347 bytes** (2,71 MiB; descarga estimada 2,42 MiB), frente a decenas de MB de players basados en WebView. Menos código y recursos = menos I/O de arranque y menos presión de memoria.
3. **Base de datos afinada:** SQLite con WAL, claves foráneas `ON DELETE CASCADE` e índices por proveedor/kind/categoría, EPG por `(provider_id, epg_id, start)` y ventana temporal. `PlaylistWriter` escribe lotes de 500 filas en transacciones independientes con `SQLiteStatement` y `sync_token`: actualiza en sitio por `(provider_id, kind, remote_id)` (conserva IDs, favoritos e historial) e inserta lo nuevo; solo al terminar elimina lo obsoleto. Si la importación se interrumpe, la lista anterior sigue visible y se conserva lo ya importado.
4. **EPG en streaming:** `XmlPullParser` (sin DOM) con detección de gzip; inserción directa con statement compilado dentro de la transacción. Si el XML falla, rollback y se conserva la guía anterior. Las consultas de la UI (`getNowNextForEpgIds`, `getProgramsForEpgIds`) están acotadas a los canales visibles y la EPG automática se omite en catálogos > 12.000 elementos.
5. **Listas ligeras y paginadas:** `RecyclerView` con IDs estables, `itemAnimator = null`, caché de vistas, payloads para refrescar solo el texto “ahora” y carga por páginas (`LIMIT/OFFSET`) en Live (120) y Catálogo (100).
6. **Guía EPG en Canvas:** `EpgGuideView` no crea una vista por programa; dibuja solo las filas visibles y los bloques que solapan la ventana horizontal, con pinturas reutilizadas y `TextUtils.ellipsize`.
7. **Imágenes sin librería:** `ImageLoader` propio con `LruCache` limitada por bytes (máx. 20 MB, 1/8 del heap como máximo), caché en disco por SHA-1, máximo 6 descargas concurrentes (no compiten con el vídeo), `inSampleSize`, `ARGB_8888` solo para logos y `RGB_565` para pósters, cancelación al reciclar vistas y fallback de iniciales coloreadas.
8. **Reproductor:** `SurfaceView`, sin `PlayerControlView`, `DefaultLoadControl` ajustado por perfil, `DefaultHttpDataSource` con timeouts cortos, petición de EPG solo para el canal actual, guardado de progreso cada 5 s y sin animaciones sobre el vídeo.
9. **Seguridad:** las contraseñas de proveedores se cifran en reposo con AES-256-GCM y una clave maestra generada en Android Keystore (`Crypto.kt`). Nunca se guardan en texto plano en SQLite.
10. **Sin procesos residentes:** no hay servicios en primer plano ni receptores de arranque; la actualización automática solo se dispara al abrir la app y solo si la lista tiene más de 24 h.
11. **JSON en streaming:** `JsonArrayStream` lee arrays Xtream de nivel superior objeto a objeto (con su propio lector de cadenas/escapes) y entrega cada elemento al parser; el DOM de 52 MB y las listas de 164.000 objetos ya no existen a la vez en memoria.
12. **M3U en streaming:** `M3uParser.parseStreaming` emite cada entrada al vuelo; no se acumula ninguna lista de 1,48 M de entradas. Las URLs `/series/` se clasifican como episodios y se omiten en M3U (para series se usa Xtream, que las carga bajo demanda).
13. **Publicación progresiva:** `RefreshManager` avisa a la UI al terminar los directos, al primer lote de películas y al finalizar; la barra superior muestra la etapa y el número de entradas procesadas.

### Medidas obtenidas

| Medida | Resultado | Cómo se obtuvo |
|---|---|---|
| Tamaño APK release firmada | **2.836.347 bytes** (2,71 MiB; descarga 2,42 MiB / 2.540.344 bytes) | `apkanalyzer apk file-size` / `download-size` |
| **Xtream MEGAOTT (panel real): total** | **28.949 canales · 164.424 películas · 66.133 series** | `LiveMegaPanelTest` (JVM + SQLite nativo, red real) |
| **Xtream MEGAOTT: tiempo** | **3,21 s** hasta directos disponibles · **13,79 s** total · 3 notificaciones progresivas · BD 88,4 MB | `MEGA_XTREAM elapsed_ms=13789 first_data_ms=3210` |
| **M3U MEGAOTT (372 MiB, 1.483.921 entradas): tiempo** | **0,45 s** hasta primeros canales · **20,54 s** total · **1.290.531 episodios omitidos** · BD 63,9 MB | `MEGA_M3U elapsed_ms=20541 first_data_ms=448` |
| Consultas paginadas sobre la BD MEGAOTT | Live 120 canales: **18 ms** · Películas 100: **51 ms** · EPG now/next de la página: **8 ms** | `MEGA_BENCH pages` tras la importación real |
| Parseo M3U con 8.000 canales | **186 ms** | `M3uParserTest.parsesLargePlaylistQuickly` (JVM) |
| Parseo XMLTV con 6.000 programas | **232 ms** | `XmltvParserTest.parsesLargeGuideEfficiently` (JVM) |
| Streaming JSON de 20.000 objetos | **227 ms** | `JsonArrayStreamTest.streamsTwentyThousandObjectsAndPrintsBenchmark` (JVM) |
| Tests JVM | **29/29** (26 unitarios + 3 Robolectric UI) + 2 tests de integración opcionales | `./gradlew testDebugUnitTest` |
| Tests instrumentados Android 14 (API 34) | **15/15** — Repository 7, RefreshManager 7, Player E2E 1 | `am instrument` sobre emulador API 34 |
| Lint | 0 errores (460 avisos: textos en español hardcodeados, KTX, RTL) | `./gradlew lintDebug` |

### Paneles masivos: qué cambia en la práctica

La cuenta de prueba **MEGAOTT** (Xtream y M3U) destapó el límite de la 1.0.0: su M3U pesa **372 MiB** con **1.483.921 entradas** (de ellas 1.290.531 episodios `/series/`), su API Xtream devuelve **112 MB de JSON** y su EPG XMLTV pesa **81 MB**. Cargar eso "de golpe" es inviable en una TV de 1 GB (el parser anterior necesitaba >400 MB solo para las películas y fallaba con `OutOfMemoryError`).

Con la 1.1.0:

1. Al pulsar **Actualizar**, los canales en directo empiezan a aparecer mientras el resto se importa (3,2 s en Xtream, 0,45 s en M3U en las pruebas).
2. La barra superior muestra **“Cargando películas… 82.500”**, **“Importando lista… 1.250.000 entradas”**, etc. La app sigue navegable y reproducible.
3. Live TV y Catálogo **solo consultan las páginas visibles**; no se cargan 29.000 canales ni 164.000 pósters en RAM.
4. La EPG automática se omite en catálogos enormes (nota visible en el estado) para no descargar 81 MB de XMLTV ni llenar el almacenamiento de la TV.
5. En M3U los episodios de series se omiten (no hay forma fiable de agruparlos); para series y VOD completo se usa la misma cuenta por **Xtream**, que los carga bajo demanda.
6. La importación es incremental y segura ante cortes: lo ya escrito se conserva y solo se eliminan filas obsoletas al completar toda la lista.

Evidencia completa: [`docs/evidence/mega-panel-integration.txt`](docs/evidence/mega-panel-integration.txt).

> **Nota honesta sobre rendimiento:** las medidas de MEGAOTT se tomaron en JVM con SQLite nativo contra el panel real (red real) y el archivo M3U completo descargado del panel; tras varias descargas seguidas el panel empezó a reiniciar conexiones hacia la IP de pruebas, por lo que la integración de red no es repetible indefinidamente. No se ha podido medir FPS/tiempo de arranque/RAM en la Haier H32K702FG (1 GB) ni en un Xiaomi TV Box físico desde el entorno de desarrollo; el diseño está orientado a ese hardware y las pruebas funcionales/estáticas sí están verificadas. Ver [docs/testing-evidence.md](docs/testing-evidence.md).

### Arquitectura

```text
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

**Flujo de datos:** `AppGraph` inicializa `Prefs`, `AppDatabase`, `IptvRepository`, `RefreshManager` y los flujos `providers`, `activeProviderId` y `libraryVersion`. Al guardar una lista, se inserta/actualiza el proveedor y se lanza `RefreshManager.refresh(id, includeEpg)`. `RefreshManager` publica `RefreshState` (etapa, nota, error) que la UI observa; al terminar incrementa `libraryVersion`. Los fragments observan `combine(activeProviderId, libraryVersion)` y recargan desde SQLite en `Dispatchers.IO`. El reproductor construye las URLs con `UrlUtils` y las fuentes de respaldo; ExoPlayer se inicializa una sola vez por actividad.

### Esquema SQLite (v1)

| Tabla | Contenido |
|---|---|
| `providers` | Credenciales (contraseña cifrada), EPG, User-Agent, caducidad Xtream, formatos |
| `categories` | Categorías por proveedor y tipo (`LIVE`/`VOD`/`SERIES`) con `sync_token` |
| `media` | Canales, películas, series y episodios (`kind`), favorito, `epg_id`, `stream_id`, `stream_url`… Índice único `(provider_id, kind, remote_id)` para conservar IDs y favoritos |
| `epg` | Programas por `epg_id` y proveedor con ventana temporal indexada |
| `history` | Último visionado y posición de VOD; se borra en cascada con el medio/proveedor |

---

## Instalación y compilación

### Instalar la APK

Copia [`release/SuperIPTV-1.1.0.apk`](release/SuperIPTV-1.1.0.apk) al dispositivo o instálala por ADB:

```bash
adb install -r release/SuperIPTV-1.1.0.apk
```

- **Android TV / Xiaomi TV Box:** activa “Orígenes desconocidos” o usa “Enviar archivos” / Downloader / ADB. La app aparece en el lanzador de Android TV con banner (`LEANBACK_LAUNCHER`).
- **Móvil:** permite instalar apps desconocidas y abre el APK.
- **Firma release:** la APK se firmó con `release/superiptv-release.jks` (alias `superiptv`). El keystore y `keystore.properties` **no se suben al repositorio** por seguridad; están solo en la copia local del proyecto. **Guarda una copia de ambos**: sin esa clave no se podrán publicar actualizaciones que instalen sobre la versión actual. En otra máquina, crea `keystore.properties` a partir de `keystore.properties.example` y coloca el `.jks` en `release/` (ignorado por Git).

### Compilar desde código

Requisitos: JDK 17, Android SDK Platform 36 y Build-Tools 35+.

```bash
git clone https://github.com/antoniojveram/super-iptv.git
cd super-iptv
cp local.properties.example local.properties   # ajusta sdk.dir si es necesario
export JAVA_HOME=/ruta/a/jdk17
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # firmada si existe keystore.properties
./gradlew testDebugUnitTest      # tests JVM + Robolectric (regenera docs/screenshots)
./gradlew lintDebug
```

Dependencias principales: AndroidX Core/Activity/Fragment/Lifecycle/RecyclerView, Kotlin Coroutines 1.10.2, OkHttp 4.12.0, Media3 1.11.1, desugaring `java.time`; pruebas: JUnit, MockWebServer, Robolectric 4.14.1 y AndroidX Test.

---

## Backend demo local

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
- Canales: La 1 (HLS), La 2 (fallback `.ts`), Deportes 1, Cine 24h, Noticias 24, Música TV; 6 películas, 4 series con episodios y EPG horaria dinámica.
- El script también se usó para cargar las imágenes de las capturas.

---

## Pruebas y verificación

### Tests JVM — 29/29 (`./gradlew testDebugUnitTest`)

- `JsonArrayStreamTest` (5): lectura incremental de arrays JSON con objetos anidados, escapes, BOM, errores del servidor, truncados y benchmark de 20.000 objetos (227 ms).
- `M3uParserTest` (7): cabeceras `url-tvg`, atributos con comas, `#EXTGRP`, `#EXTVLCOPT`, cabeceras `url|Header`, clasificación LIVE/MOVIE/EPISODE por ruta, `parseStreaming` incremental, IDs estables, lista de 8.000 canales (benchmark 186 ms).
- `XtreamParserTest` (5): auth válida/inválida, categorías, live, VOD, series, episodios con temporadas, `get_vod_info`, campos nulos y parsers de objeto individual.
- `XmltvParserTest` (4): husos horarios, alias, gzip, 6.000 programas (benchmark 232 ms), helpers de formato.
- `UrlUtilsTest` (5): normalización de servidor, codificación de usuario/contraseña, URLs de live/VOD/episodios/XMLTV, fallback `.m3u8`→`.ts`, elección de formato.
- `RobolectricUiSmokeTest` (1), `RobolectricTvSmokeTest` (1) y `RobolectricPagingTest` (1): renderizan móvil/TV (15 capturas en `docs/screenshots/`) y comprueban con 2.600 canales + 1.500 películas que Live carga 120→240 al hacer scroll, Catálogo 100→200 y la guía se limita a 300 filas.
- `LiveMegaPanelTest` (2, **opcional**): se omite si no existen las variables de entorno `SUPERIPTV_LIVE_XTREAM_URL/USER/PASS` o `SUPERIPTV_LIVE_M3U_URL/FILE`; con ellas importa el panel MEGAOTT real y valida recuentos, notificaciones progresivas, omisión de EPG y consultas paginadas. Evidencia en [`docs/evidence/mega-panel-integration.txt`](docs/evidence/mega-panel-integration.txt).

### Tests instrumentados en Android 14 (API 34) — 15/15

- `RepositoryTest` (7): CRUD y cifrado de contraseña, refresco M3U conservando IDs/favoritos/categorías, parseo Xtream + episodios + búsqueda con `%` + historial, importación EPG con alias/gzip/now-next/rollback, borrado en cascada, `PlaylistWriter` progresivo con sync interrumpido y consultas paginadas/EPG acotada.
- `RefreshManagerTest` (7): flujo Xtream completo contra `MockWebServer`, credenciales incorrectas, M3U URL con EPG descubierta, archivo M3U local, HTTP 404, M3U sin EPG y M3U grande (1.200 directos + 5 películas + 700 episodios) con streaming, omisión de episodios y notificaciones progresivas.
- `PlayerInstrumentationTest` (1): contra el backend demo por HTTP real; ExoPlayer alcanza `STATE_READY` en **La 1** (HLS `.m3u8` + segmentos) y en **La 2** (`.m3u8` 404 → fallback automático a `.ts`).

Resultados detallados, comandos y extractos de logs: [`docs/testing-evidence.md`](docs/testing-evidence.md) y [`docs/evidence/`](docs/evidence/) (incluye [`mega-panel-integration.txt`](docs/evidence/mega-panel-integration.txt)).

---

## Roadmap

Consulta [`docs/ROADMAP.md`](docs/ROADMAP.md). Próximos objetivos: validación en hardware real (Haier 1 GB / Xiaomi TV Box), recordatorios y búsqueda en EPG, historial “Continuar viendo”, catch-up/timeshift, grabación DVR, PIN parental y backup cifrado.

**Limitaciones conocidas actuales:** sin grabación, multiview, catch-up/timeshift, descargas offline, PIN infantil, recordatorios EPG ni backup entre dispositivos; la ventana de guía es de 18 h; **en M3U los episodios de series se omiten** (usa Xtream para series); **la EPG automática se omite en catálogos > 12.000 elementos**; no probado aún en hardware físico desde el entorno de desarrollo.

---

## Contribuir y seguridad

La rama `main` está **protegida**:

- Nadie puede hacer push directo salvo el propietario; los cambios entran por **Pull Request**.
- Se requiere **1 aprobación de `@antoniojveram`** (CODEOWNERS), CI en verde, conversaciones resueltas e historial lineal (squash).
- No se permite force-push ni borrar `main`.

Lee [`CONTRIBUTING.md`](CONTRIBUTING.md) antes de abrir tu PR y respeta el [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md). Para vulnerabilidades, usa el [aviso privado de seguridad](https://github.com/antoniojveram/super-iptv/security/advisories/new) según [`SECURITY.md`](SECURITY.md); **no publiques credenciales ni vulnerabilidades en issues**.

## Licencia y aviso legal

- Código bajo licencia **[MIT](LICENSE)** © 2026 antoniojveram.
- Super IPTV **no incluye, aloja ni distribuye canales, listas ni credenciales**. El usuario es responsable de usar únicamente contenido y servicios a los que tenga derecho de acceso.
- No hay analítica, publicidad, cuentas ni envío de datos a servidores del desarrollador. La app solo se conecta a las URLs de lista, EPG y streaming que el usuario configura.
- Las contraseñas se cifran con Android Keystore. El APK permite tráfico HTTP porque muchos proveedores IPTV lo usan; se recomienda HTTPS siempre que el proveedor lo soporte.

<p align="center"><sub>Hecho con Kotlin, Media3 y mucho cariño por la TV lenta. ⚡</sub></p>
