# Guía de contribución

¡Gracias por querer mejorar **Super IPTV**! Este proyecto prioriza el rendimiento en dispositivos modestos (TV de 1 GB de RAM, TV Box y móviles), el uso con mando a distancia y la privacidad.

Al participar aceptas cumplir el [Código de Conducta](CODE_OF_CONDUCT.md). Para vulnerabilidades, sigue [SECURITY.md](SECURITY.md) y **no abras issues públicos**.

---

## Flujo de trabajo (rama `main` protegida)

La rama `main` está protegida:

- **No se aceptan pushes directos** de colaboradores externos.
- Todos los cambios entran mediante **Pull Request (PR)** desde tu fork o rama.
- Se requiere **1 aprobación del propietario** (`@antoniojveram`, revisión obligatoria de CODEOWNERS).
- Las revisiones caducan al subir nuevos commits y las conversaciones deben resolverse.
- El check **CI / Build & test** debe pasar antes del merge.
- El merge es **squash** con historial lineal; no se permite force-push ni borrar `main`.

### Pasos

1. Abre un issue (plantilla de error o mejora) si aún no existe; para cambios grandes, consúltalo antes.
2. Haz **fork** del repositorio y crea una rama descriptiva:
   ```bash
   git switch -c feat/nombre-corto
   # o fix/, perf/, docs/...
   ```
3. Desarrolla con commits pequeños siguiendo [Conventional Commits](https://www.conventionalcommits.org/):
   - `feat: añade recordatorios de EPG`
   - `fix: corrige fallback ts cuando m3u8 devuelve 403`
   - `perf: evita consultas EPG repetidas en LiveFragment`
4. Añade o actualiza pruebas y ejecuta la batería local (ver abajo).
5. Abre el Pull Request a `main` completando la plantilla. El CI se ejecutará automáticamente.
6. Atiende la revisión de `@antoniojveram`; si pide cambios, sube commits a la misma rama.
7. Cuando el CI esté en verde y el propietario apruebe, el PR se integrará con squash.

---

## Entorno de desarrollo

Requisitos:

- JDK 17
- Android SDK Platform 36 y Build-Tools 35.0.0
- Python 3 + Pillow y `ffmpeg` (solo para medios demo y capturas)

```bash
git clone https://github.com/tu-usuario/super-iptv.git
cd super-iptv
cp local.properties.example local.properties   # ajusta sdk.dir
# keystore.properties solo es necesario para firmar releases; no lo incluyas en commits
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

> Para comprobar la reproducción real con el backend demo: `scripts/generate_demo_media.sh` + `scripts/mock_iptv_server.py` y ejecuta `PlayerInstrumentationTest` en un emulador/dispositivo (ver README §7).

---

## Pautas de código

- **Kotlin oficial** (`kotlin.code.style=official`), 4 espacios, sin imports sin usar.
- **Rendimiento primero**:
  - Nada de trabajo pesado en el hilo principal; usa `Dispatchers.IO` y `lifecycleScope`/`viewLifecycleOwner`.
  - No añadas dependencias pesadas ni frameworks (DI por reflexión, ORM, carga de imágenes, UI declarativa) sin justificarlo en el PR.
  - Mantén ligeros los `onBindViewHolder`, `onDraw` y el parseo de listas/EPG.
  - Respeta los perfiles de memoria y el diseño para 1 GB de RAM.
- **UI**: compatible con mando a distancia (foco visible, D-pad), textos en español en `strings`/layouts coherentes, accesibilidad (`contentDescription`) en controles nuevos.
- **Datos**: cualquier acceso nuevo a SQLite debe ir por `IptvRepository`; las actualizaciones de listas deben ser atómicas y conservar IDs/favoritos.
- **Seguridad y privacidad**: nunca envíes credenciales, keystores, `keystore.properties`, `local.properties` ni listas reales. Las contraseñas se guardan cifradas con `Crypto.kt`.
- **Pruebas**:
  - Lógica pura en `app/src/test/...` (JUnit).
  - Flujos de datos/red en `app/src/androidTest/...` (AndroidJUnit4 + MockWebServer).
  - Cambios de UI: añade/actualiza capturas Robolectric en `docs/screenshots/` (se regeneran con `./gradlew testDebugUnitTest` si el backend demo está activo; si no, se usa el fallback de iniciales).

---

## Checklist antes de pedir revisión

- [ ] `./gradlew testDebugUnitTest lintDebug assembleDebug` pasa en local.
- [ ] El PR explica el qué, el porqué y el cómo se probó.
- [ ] Sin secretos ni datos personales en código, tests, capturas o logs.
- [ ] Documentación actualizada (`README.md`, `README.en.md`, `CHANGELOG.md`, `docs/ROADMAP.md`) si procede.

Gracias por contribuir con respeto y paciencia: los PRs se revisan lo antes posible.
