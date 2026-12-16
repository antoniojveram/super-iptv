# Política de seguridad

Super IPTV se toma en serio la privacidad y la seguridad de sus usuarios. La app no envía datos a servidores del desarrollador; las contraseñas de los proveedores se cifran con AES-256-GCM usando Android Keystore.

## Versiones soportadas

| Versión | Soporte de seguridad |
|---|---|
| 1.0.x | ✅ |
| < 1.0 | ❌ |

## Cómo reportar una vulnerabilidad

**No abras un issue público** para vulnerabilidades ni publiques credenciales, listas privadas o datos personales.

1. Entra en [Security → Advisories → New draft advisory](https://github.com/antoniojveram/super-iptv/security/advisories/new) (GitHub Private Vulnerability Reporting).
2. Incluye, si es posible:
   - versión de Super IPTV y origen (release oficial o compilación propia);
   - dispositivo, versión de Android y si es TV/TV Box/móvil;
   - pasos para reproducir y prueba de concepto;
   - impacto estimado (fuga de credenciales, ejecución remota, denegación de servicio, etc.).
3. No adjuntes listas reales ni credenciales de terceros; usa el backend demo o datos sintéticos.

### Qué puedes esperar

- Confirmación de recepción en un plazo orientativo de **72 horas**.
- Evaluación inicial y plan de corrección en un plazo orientativo de **7 días**.
- Crédito en las notas de la release si lo deseas, una vez publicada la corrección.
- Trabajamos con divulgación coordinada: te pedimos no publicar detalles antes de que exista un parche.

## Alcance

**En alcance**

- Código de la app (Kotlin, manifiesto, workflows, scripts del repositorio).
- Manejo de credenciales y cifrado en reposo (`Crypto.kt`).
- Parseo de M3U, Xtream, XMLTV y contenido remoto (posible XSS/inyección, agotamiento de memoria, path traversal en archivos locales, etc.).
- Seguridad de la cadena de suministro y del proceso de release (firma, dependencias, GitHub Actions).

**Fuera de alcance**

- Contenido, disponibilidad o legalidad de las listas/proveedores IPTV del usuario.
- Servidores de terceros a los que la app se conecta.
- Ingeniería social o dispositivos comprometidos/rooteados.
- El hecho de que la app permita HTTP en claro: es intencional por compatibilidad con proveedores; se recomienda HTTPS siempre que sea posible.

## Buenas prácticas del proyecto

- La rama `main` está protegida: PR obligatorio, revisión del propietario, checks de CI y sin force-push.
- Los secretos de firma (`release/*.jks`, `keystore.properties`) y `local.properties` **nunca** se suben al repositorio.
- Los workflows de GitHub Actions usan permisos mínimos (`contents: read`) y no reciben secretos en PRs externos.
- Dependabot vigila dependencias de Gradle y de GitHub Actions; el código escanea alertas de seguridad y secret scanning de GitHub.
- Investigación de buena fe: no accedas a datos de otros usuarios, no degradas servicios y limita las pruebas a tu propio entorno. No emprenderemos acciones legales contra investigaciones de buena fe que respeten esta política.
