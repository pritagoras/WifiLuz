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
- Opcionalmente, avisa cuando el Wi-Fi recupera Internet (ver abajo).
- No requiere cuenta ni conexión a Internet.

## Recuperación de Internet

Escucha las redes Wi-Fi (`NetworkCallback`) y avisa una vez cuando una conexión que tenía Internet (`NET_CAPABILITY_VALIDATED`) lo pierde durante al menos 10 segundos y lo recupera. No repara ni reconecta el Wi-Fi, y no usa temporizadores, reintentos ni wake locks. Corre dentro del mismo servicio en primer plano que la alarma.

Límites:

- Android no vuelve a probar periódicamente una red validada: si el router pierde Internet y el teléfono no genera tráfico que falle, la pérdida puede no registrarse y entonces no hay aviso.
- Tras una pérdida, Android reintenta con pausas de hasta 10 minutos, así que el aviso puede demorar, sobre todo con la pantalla apagada.
- Si el Wi-Fi se desconecta (por ejemplo, al reiniciar el router), no cuenta como recuperación; para eso está la alarma Wi-Fi.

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
7. Recuperación de Internet: sin apagar el Wi-Fi, desconectar el cable de Internet del router, abrir una página, comprobar el estado «sin Internet» y volver a conectarlo. Repetir con la app cerrada y la pantalla apagada.

Un router con batería de respaldo puede seguir transmitiendo Wi-Fi durante un corte eléctrico. También pueden producirse avisos por desconexiones de Wi-Fi o carga que no sean causadas por un corte de luz. No debe utilizarse como sistema de seguridad ni como medición eléctrica.

## Publicar en Play Store

1. Crear y guardar fuera del repositorio una clave de subida propia (alias `upload`) y conservar una copia segura.
2. Generar un Android App Bundle firmado con esa clave.
3. Completar la ficha con los textos de `play/FICHA.md` y los recursos de `play/`.
4. Alojar `PRIVACIDAD.md` en una URL pública y reemplazar el correo de contacto de ejemplo antes de enviar la app.
5. Declarar en Play Console el servicio en primer plano de tipo `specialUse` y aportar la explicación y el video de demostración indicados en `play/FICHA.md`.
6. En cada versión nueva, incrementar `versionCode` en `app/build.gradle.kts`.