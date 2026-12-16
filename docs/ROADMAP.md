# Roadmap

Super IPTV prioriza **rendimiento**, **fiabilidad de reproducción**, **mando a distancia** y **privacidad**. Las propuestas se ordenan según ese criterio; consulta [CONTRIBUTING.md](../CONTRIBUTING.md) antes de abrir un PR.

## v1.0 — Publicada (2026-12-16)

- [x] Listas Xtream Codes, M3U URL y archivo local
- [x] Televisión en directo con categorías, favoritos y recientes
- [x] Guía EPG en parrilla con zoom y navegación D-pad
- [x] Películas, series y episodios bajo demanda
- [x] Búsqueda instantánea
- [x] Reproductor Media3 con fallback `.m3u8` ↔ `.ts`, PiP y reanudación VOD
- [x] Cifrado de credenciales con Android Keystore
- [x] Backend demo local, pruebas JVM/instrumentadas y documentación

## v1.1 — Publicada (2026-12-16): rendimiento para paneles masivos

- [x] Importación Xtream en streaming objeto a objeto (`JsonArrayStream`), sin DOM ni listas de 160k objetos
- [x] Importación M3U en streaming entrada a entrada (`M3uParser.parseStreaming`)
- [x] Persistencia por lotes de 500 filas (`PlaylistWriter`) con IDs/favoritos preservados y limpieza solo al finalizar
- [x] Publicación progresiva en la UI (directos → películas → series) con etapa y contador de entradas
- [x] Paginación en Live TV (120) y Catálogo (100); guía EPG limitada a 300 filas y consultas EPG acotadas
- [x] Omisión automática de EPG masiva (> 12.000 elementos) y de episodios de series en M3U
- [x] Cola del reproductor acotada a 1.500 canales
- [x] Verificado con MEGAOTT real: 28.949 canales / 164.424 películas / 66.133 series en ~14 s y M3U de 372 MiB / 1,48 M entradas en ~21 s

## v1.2 — Próximo objetivo (fiabilidad y experiencia de TV)

- [ ] **Probarlo en hardware real** (Haier H32K702FG de 1 GB y Xiaomi TV Box) y publicar métricas de arranque/RAM/FPS
- [ ] **Recordatorios y avisos de EPG** (“Avisar cuando empiece”)
- [ ] **Búsqueda dentro de la guía EPG** (por título y descripción)
- [ ] **Historial de reproducción VOD** con “Continuar viendo” en Catálogo
- [ ] **Gestión de categorías**: ocultar/mostrar y reordenar
- [ ] **Mejoras de accesibilidad**: descripciones TalkBack, tamaños de texto y contraste
- [ ] **Diagnóstico de reproducción** en Ajustes (último error, codec, bitrate, resolución)

## v1.3 — Funciones avanzadas de IPTV

- [ ] **Catch-up / archivo Xtream** (`tv_archive`) desde la guía EPG
- [ ] **Timeshift** en directo cuando el proveedor lo permita
- [ ] **Grabación DVR** local (con almacenamiento externo/SD)
- [ ] **Multiview** de 2–4 canales (solo dispositivos con RAM suficiente)
- [ ] **Perfiles infantiles / PIN parental** y bloqueo de categorías
- [ ] **Backup/restauración** de ajustes y listas (exportación cifrada)
- [ ] **Reproductor externo** opcional (VLC, MPV) y selector de decodificador hardware/software

## v2.0 — Ecosistema

- [ ] Soporte de **multicast UDP / RTSP / RTMP** para proveedores de red local
- [ ] **Android TV: modo hotel / kiosco** y arranque automático opcional
- [ ] **Wear OS / Android Auto** no previsto; foco en TV, TV Box y móvil
- [ ] **Sincronización opcional cifrada** entre dispositivos del usuario (opt-in, sin cuentas obligatorias)
- [ ] **Internacionalización** completa (español/inglés y otros idiomas)

## Principios que no se negocian

1. **Ligero por diseño**: sin WebView, sin frameworks pesados, sin servicios residentes innecesarios.
2. **Sin anuncios ni trackers**.
3. **Privacidad por defecto**: las credenciales no salen del dispositivo.
4. **Contenido legal**: la app no incluye ni distribuye listas ni canales.

¿Quieres proponer algo? Abre un issue con la plantilla de mejora o envía un PR siguiendo [CONTRIBUTING.md](../CONTRIBUTING.md).
