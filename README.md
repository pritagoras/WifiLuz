# Volvió

**Volvió la luz. Volvió.**

Volvió es una alarma para Android que avisa cuando regresa alguna de las señales elegidas: la conexión Wi-Fi, la carga del teléfono o ambas.

No mide directamente la red eléctrica: usa la reconexión Wi-Fi o el regreso de la carga como indicadores indirectos de que volvió la energía.

## Qué hace

- Vigila la conexión Wi-Fi y detecta cuando se pierde y vuelve.
- Puede vigilar la carga del teléfono y avisar cuando se interrumpe y se restablece.
- Permite elegir una señal o ambas.
- Reproduce un tono del sistema, un archivo de audio o una alarma incluida en la app.
- Mantiene una notificación visible mientras la vigilancia está activa.
- Opcionalmente, recupera Internet cuando el Wi-Fi sigue conectado pero dejó de dar acceso (ver abajo).
- No requiere cuenta. La alarma no necesita Internet.

## Recuperación de Internet

Cuando el Wi-Fi queda sin Internet, Volvió espera el tiempo elegido, pide a Android que valide de nuevo la red (`reportNetworkConnectivity`) y repite hasta 5 veces con esperas de 30 s a 4 min, con un máximo de 10 intentos cada 30 minutos. Después avisa y deja solo la comprobación periódica.

Límites de Android:

- Desde Android 10 una app no puede encender, apagar ni reconectar el Wi-Fi. Volvió abre el panel de red para que lo hagas vos. En Android 7 a 9 tampoco usa las API antiguas.
- No puede reparar el router ni al proveedor, ni completar un portal cautivo.
- Si Android sigue considerando válida una red caída, la detección depende de la comprobación periódica.
- Las esperas se pausan mientras el procesador duerme. Solo la confirmación y el primer intento mantienen el equipo despierto.
- Si se fuerza la detención de la app, o el fabricante la cierra para ahorrar batería, no funciona hasta abrirla otra vez.

## Identidad Android

- Nombre visible: **Volvió**
- Application ID y namespace: `com.pritagoras.volvio`
- `minSdk`: 24
- `targetSdk`: 36
- `compileSdk`: 36.1

El identificador de aplicación debe mantenerse estable una vez publicada la app en Google Play.

## Compilar

Requiere JDK 21, Gradle 9.3.1 y Android SDK 36.1.

    gradle :app:testDebugUnitTest
    gradle :app:assembleDebug

El workflow de GitHub Actions ejecuta los tests, compila el APK de depuración y comprueba que el bundle de release se pueda generar. La clave temporal del workflow es solo para esa comprobación; **no sirve para publicar ni actualizar la app en Play Store**.

## Prueba manual antes de publicar

1. Activar con Wi-Fi conectado, apagar el router, esperar y volver a encenderlo.
2. Repetir con la pantalla apagada y la app en segundo plano.
3. Activar sin Wi-Fi y volver a conectar el teléfono a una red Wi-Fi.
4. Probar solo cargador: enchufar, activar, interrumpir la corriente y devolverla.
5. Probar las dos opciones: la alarma debe sonar cuando vuelva cualquiera de las señales seleccionadas.
6. Probar con ahorro de batería activado y con el teléfono reiniciado.
7. Recuperación de Internet: desconectar el cable de Internet del router (sin apagar el Wi-Fi), esperar y volver a conectarlo. Repetir con la app cerrada y la pantalla apagada.
8. Probar en una red con portal cautivo, cambiar de red durante un corte y reiniciar el teléfono con la función activada.

Un router con batería de respaldo puede seguir transmitiendo Wi-Fi durante un corte eléctrico. También pueden producirse avisos por desconexiones de Wi-Fi o carga que no sean causadas por un corte de luz. No debe utilizarse como sistema de seguridad ni como medición eléctrica.

## Publicar en Play Store

1. Crear y guardar fuera del repositorio una clave de subida propia (alias `upload`) y conservar una copia segura.
2. Generar un Android App Bundle firmado con esa clave.
3. Completar la ficha con los textos de `play/FICHA.md` y los recursos de `play/`.
4. Alojar `PRIVACIDAD.md` en una URL pública y reemplazar el correo de contacto de ejemplo antes de enviar la app.
5. Declarar en Play Console el servicio en primer plano de tipo `specialUse` y aportar la explicación y el video de demostración indicados en `play/FICHA.md`.
6. En cada versión nueva, incrementar `versionCode` en `app/build.gradle.kts`.