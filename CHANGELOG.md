# Changelog

Todos los cambios relevantes de este proyecto se documentan en este archivo.

El formato sigue [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y el proyecto usa [Versionado Semántico](https://semver.org/lang/es/).

## [Unreleased]

### Planeado
- Consulta [docs/ROADMAP.md](docs/ROADMAP.md) para las próximas funciones (catch-up, grabación, recordatorios, backup, etc.).

## [1.1.0] - 2026-12-16

Versión centrada en **rendimiento real con paneles masivos** (probada con la cuenta MEGAOTT: 28.949 canales, 164.424 películas, 66.133 series y un M3U de 372 MiB con 1,48 millones de entradas).

### Añadido

- **Importación progresiva en streaming para Xtream:** nuevo lector JSON incremental (`JsonArrayStream`) que procesa un objeto cada vez, sin construir `JSONArray`/DOM; las secciones de directos, películas y series se importan secuencialmente en lotes de 500 filas mediante `PlaylistWriter`.
- **Importación progresiva en streaming para M3U:** `M3uParser.parseStreaming` emite cada entrada al vuelo; el M3U se persiste por lotes mientras se descarga y los canales aparecen en la interfaz antes de terminar.
- **Publicación progresiva en la UI:** los directos se notifican en cuanto están escritos, las películas al commitear el primer lote y las series al finalizar; `RefreshState` muestra el número de entradas procesadas.
- **Paginación en SQLite:** `getLiveChannels` y `getCatalogItems` aceptan `limit`/`offset`; Live TV carga páginas de 120 canales y Catálogo páginas de 100 títulos al hacer scroll.
- **EPG acotada:** `getNowNextForEpgIds` y `getProgramsForEpgIds` limitan las consultas a los canales visibles; la guía EPG limita a 300 filas por vista.
- **Cola del reproductor acotada:** máximo 1.500 canales, priorizando la categoría del canal actual en paneles gigantes.
- **Omisión automática de EPG masiva:** si el catálogo importado supera 12.000 elementos, no se descarga la guía XMLTV automáticamente (el panel de prueba sirve 81 MB de XMLTV) y se informa en el estado.
- **M3U:** clasificación por ruta (`/series/` → episodio, `/movie/` → película) y omisión de episodios de series en M3U (1.290.531 entradas en el panel de prueba), recomendando Xtream para series.
- **Tests:** `LiveMegaPanelTest` (opcional, por variables de entorno) contra el panel real; `RobolectricPagingTest` (UI con 2.600 canales y 1.500 películas); pruebas de `JsonArrayStream`, parseo incremental M3U y `PlaylistWriter`.

### Rendimiento medido (JVM, SQLite nativo, red real)

- Xtream MEGAOTT: **3,2 s** hasta tener directos disponibles; **13,8 s** de importación completa; base de datos 88 MB; primera página de canales 18 ms.
- M3U MEGAOTT (372 MiB): **0,45 s** hasta los primeros canales; **20,5 s** de importación completa; base de datos 64 MB; 1.290.531 episodios omitidos.
- Sin `OutOfMemoryError` en el proceso de pruebas (heap de 512 MB); antes fallaba con 512 MB en M3U y necesitaba ~405 MB solo para el VOD de Xtream.

### Seguridad

- El test de integración opcional no contiene credenciales: se activa con variables de entorno (`SUPERIPTV_LIVE_*`).
- Se mantiene la protección de `main`, CI, CodeQL y secret scanning.

## [1.0.0] - 2026-12-16

Primera versión pública y estable de Super IPTV: reproductor IPTV nativo para Android TV, Xiaomi TV Box y móvil.

### Añadido

- **Proveedores**: Xtream Codes (live, VOD, series, EPG XMLTV, caducidad/conexiones), listas M3U/M3U8 por URL y archivo local, múltiples perfiles, edición/borrado y actualización atómica con conservación de IDs y favoritos.
- **Televisión en directo**: rejilla adaptativa, categorías con contadores, Todos / ★ Favoritos / Recientes, logos con caché y EPG “ahora”.
- **Guía EPG**: parrilla horizontal de 18 h dibujada en Canvas, zoom, botón “Ahora”, navegación con D-pad/táctil, panel de programa y línea de tiempo actual.
- **Catálogo**: películas y series con categorías, fichas con metadatos enriquecidos (`get_vod_info`), temporadas y episodios bajo demanda (`get_series_info`).
- **Búsqueda instantánea** con filtros Todo / TV / Películas / Series y escape de comodines SQL.
- **Reproductor Media3 (ExoPlayer)**: HLS, DASH, MP4/MKV y MPEG-TS; fallback automático `.m3u8` ↔ `.ts`; reconexión con backoff; perfiles de búfer Ahorro/Equilibrado/Amplio; aspecto Ajuste/Rellenar/Estirar; selección de audio y subtítulos; panel lateral de canales con búsqueda; zapping con mando; Picture-in-Picture en Android 8+; reanudación y guardado de progreso en VOD.
- **Ajustes**: búfer, EPG automática, actualización al abrir, reanudar último canal, PiP, números de canal, User-Agent global y limpieza de caché de imágenes.
- **Marca y documentación**: README en español e inglés, capturas de móvil y Android TV, banner e identidad visual, backend demo local con medios sintéticos, evidencias de pruebas.
- **Comunidad**: plantillas de issue/PR, CODEOWNERS, guía de contribución, política de seguridad, código de conducta, changelog y roadmap.

### Seguridad

- Contraseñas de proveedores cifradas en reposo con AES-256-GCM y clave maestra en Android Keystore.
- Sin anuncios, trackers ni Google Play Services; sin permisos innecesarios.
- Rama `main` protegida: PR obligatorio, aprobación del propietario y checks de CI.
- El keystore de firma y los archivos locales (`keystore.properties`, `local.properties`) nunca se incluyen en el repositorio.

### Rendimiento

- APK release firmada de **2,70 MiB** (2.826.871 bytes) con R8 y reducción de recursos.
- SQLite en WAL con `SQLiteStatement`, transacciones atómicas y sincronización por tokens.
- Parser XMLTV en streaming con `XmlPullParser` (sin DOM); 6.000 programas en ~272 ms (JVM).
- Parser M3U para 8.000 canales en ~303 ms (JVM).
- Caché de imágenes propia (memoria + disco + 6 descargas concurrentes máximo).
- EPG en Canvas que solo dibuja filas visibles; RecyclerView con IDs estables y payloads.

### Pruebas

- 20/20 tests JVM (18 unitarios + 2 Robolectric UI).
- 12/12 tests instrumentados en Android 14 (API 34): repositorio, refresco Xtream/M3U/EPG y reproducción E2E con HLS y fallback TS.
- Lint: 0 errores.

### Limitaciones conocidas

- Sin grabación, multiview, catch-up/timeshift, descargas offline, PIN infantil, recordatorios EPG ni backup entre dispositivos.
- No probado en hardware físico Haier H32K702FG ni Xiaomi TV Box desde el entorno de desarrollo; ver [docs/testing-evidence.md](docs/testing-evidence.md).

[Unreleased]: https://github.com/antoniojveram/super-iptv/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/antoniojveram/super-iptv/releases/tag/v1.1.0
[1.0.0]: https://github.com/antoniojveram/super-iptv/releases/tag/v1.0.0
