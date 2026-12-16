## Resumen

<!-- Explica brevemente qué cambia y por qué. Enlaza el issue si existe: Closes #123 -->

## Tipo de cambio

- [ ] Corrección de error (`fix`)
- [ ] Nueva funcionalidad (`feat`)
- [ ] Mejora de rendimiento (`perf`)
- [ ] Documentación (`docs`)
- [ ] Pruebas (`test`)
- [ ] Mantenimiento / CI / dependencias (`chore`, `ci`, `build`)
- [ ] Cambio incompatible (`BREAKING CHANGE`)

## ¿Cómo se ha probado?

- [ ] `./gradlew testDebugUnitTest` (JVM + Robolectric)
- [ ] `./gradlew lintDebug`
- [ ] `./gradlew assembleDebug`
- [ ] Prueba manual en dispositivo/emulador: <!-- indica modelo y versión de Android -->
- [ ] Prueba con mando a distancia / D-pad (si afecta a UI de TV)
- [ ] Prueba con backend demo (`scripts/mock_iptv_server.py`) (si afecta a red/reproductor)

## Checklist

- [ ] El código sigue el estilo del proyecto y no añade dependencias innecesarias.
- [ ] He añadido o actualizado pruebas para el cambio.
- [ ] El cambio está orientado al rendimiento (RAM, arranque, listas grandes) y no bloquea el hilo principal.
- [ ] La UI es usable con mando a distancia y en pantallas pequeñas (si aplica).
- [ ] No se han incluido credenciales, keystores, listas privadas ni datos personales.
- [ ] La documentación (README, CHANGELOG, ROADMAP) está actualizada si aplica.

## Capturas o notas para la revisión

<!-- Opcional: antes/después, GIF corto o decisiones de diseño relevantes -->
