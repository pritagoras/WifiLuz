# LuzWiFi

Alarma para Android que suena cuando vuelve el Wi-Fi o la carga después de un corte de luz.

## Compilar

Requiere JDK 21, Gradle 9.3.1 y Android SDK 36.1. La build de depuración usa
`debug.keystore` en la raíz (ver `.github/workflows/build-apk.yml`).

    gradle :app:testDebugUnitTest
    gradle :app:assembleDebug

## Prueba manual antes de publicar

1. Activar con Wi-Fi conectado, apagar el router, esperar y volver a prenderlo.
2. Repetir con la pantalla apagada, sin cargador y con un corte de 30 minutos o más.
3. Activar sin Wi-Fi y prender el router.
4. Solo cargador: enchufar, activar, cortar la corriente y devolverla.
5. Las dos opciones: debe sonar con la primera que vuelva.

## Publicar en Play Store

1. Android Studio: Build > Generate Signed Bundle/APK > Android App Bundle, variante `release`.
2. Crear la clave de subida (alias `upload`), guardarla fuera del repo y hacer una copia.
3. Subir el AAB a Play Console. Textos e imágenes en `play/`.
4. En cada versión nueva, subir `versionCode` en `app/build.gradle.kts`.
