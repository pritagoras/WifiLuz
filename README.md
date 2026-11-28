# LuzWiFi

Alarma para Android que suena cuando el Wi-Fi vuelve después de un corte de luz.

## Compilar

Requiere JDK 17, Gradle 9.3.1 y Android SDK 36.1. La build de depuración usa
`debug.keystore` en la raíz (ver `.github/workflows/build-apk.yml`).

    gradle :app:testDebugUnitTest
    gradle :app:assembleDebug

## Prueba manual antes de publicar

1. Activar con Wi-Fi conectado, apagar el router, esperar y volver a prenderlo.
2. Repetir con la pantalla apagada, sin cargador y con un corte de 30 minutos o más.
3. Activar sin Wi-Fi y prender el router.

## Pendiente para Play Store

- `applicationId` definitivo.
- AAB release firmado.
- Tipo de servicio en primer plano y su declaración.
- Publicar la política de privacidad (`PRIVACIDAD.md`).
