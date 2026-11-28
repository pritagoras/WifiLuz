# Textos para Play Console

## Nombre
LuzWiFi

## Descripción breve
Suena cuando vuelve el Wi-Fi o la carga después de un corte de luz.

## Descripción completa
¿Se cortó la luz y querés enterarte cuando vuelve? Activá LuzWiFi y suena la alarma cuando tu teléfono vuelve a conectarse al Wi-Fi o a cargar. Podés usar una opción o las dos.

- Si lo activás sin señal, suena en la próxima conexión.
- Si lo activás con señal, suena si se corta y vuelve.
- Con el cargador, dejá el teléfono enchufado antes de activar.
- Elegí tu canción o un tono del sistema.
- Sin cuentas, sin publicidad y sin acceso a internet.

LuzWiFi detecta la conexión Wi-Fi o la carga del teléfono. El ahorro de batería de algunos teléfonos puede demorar o impedir la alarma, así que no la uses para algo crítico.

## Declaración del servicio en primer plano (specialUse, en inglés)
**Functionality:** The user arms an alarm before sleeping during or before a power outage. The service waits for the phone to reconnect to Wi-Fi or start charging again and then plays an alarm sound. It runs only after the user taps the power button, shows an ongoing notification, and can be stopped from the app or the notification.

**Impact if deferred or interrupted:** The alarm would ring late or never, so the user would miss the moment power returns.

**Why no other type fits:** No media plays while waiting, and there is no data transfer, location or connected device interaction.

## Video para la declaración
Mostrar: abrir la app, tocar activar con Wi-Fi, ver la notificación, apagar el router, prenderlo, la alarma suena, apagarla.
