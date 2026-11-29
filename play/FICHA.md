# Textos para Play Console

## Nombre
Volvió

## Firma
Volvió la luz. Volvió.

## Descripción breve
Tu alarma te avisa cuando vuelve el Wi-Fi o la carga.

## Descripción completa
¿Se cortó la luz y querés enterarte cuando vuelve? Activá Volvió y elegí cómo detectar el regreso: por Wi-Fi, por la carga del teléfono o mediante ambas opciones.

- Si activás la vigilancia con Wi-Fi conectado, espera a que se interrumpa y vuelva la conexión.
- Si la activás sin Wi-Fi, avisa cuando el teléfono vuelve a conectarse.
- Con la opción de carga, dejá el teléfono enchufado antes de activar la vigilancia.
- Podés elegir un archivo de audio, un tono del sistema o el sonido incluido.
- La vigilancia permanece activa con una notificación y podés detenerla desde la app o desde esa notificación.
- Recuperación de Internet (opcional): avisa cuando tu Wi-Fi recupera Internet sin haberse desconectado.
- Sin cuentas, sin publicidad y sin permiso de acceso a Internet.

Volvió utiliza la reconexión Wi-Fi o el regreso de la carga como indicadores indirectos de que volvió la energía; no mide directamente la red eléctrica. Un router con batería de respaldo, un cambio de red Wi-Fi o una reconexión no relacionada con un corte de luz pueden modificar cuándo se activa la alarma. El ahorro de batería de algunos teléfonos también puede demorar o impedir la detección. No debe utilizarse para situaciones críticas.

## Declaración del servicio en primer plano (specialUse, en inglés)
**Functionality:** The service has two user-controlled features. (1) The user arms an alarm before or during a power outage. The service waits for one or both selected signals (Wi-Fi connectivity and charging state) to drop and return, then plays an alarm sound. The alarm runs only after the user taps the power button. (2) If the user turns on "Internet recovery", the same service listens to Wi-Fi network callbacks and notifies when the connected Wi-Fi gets validated Internet access back; it restarts after a reboot only if left on. It shows an ongoing notification and each feature can be turned off.

**Impact if deferred or interrupted:** The alarm could ring late, or the loss and return of Internet access would go unnoticed while the app is closed.

**Why no other type fits:** No media plays while waiting, and the service does not perform data transfer, location tracking, or connected-device interaction. It monitors Android network and battery-state callbacks.

## Video para la declaración
Mostrar: abrir Volvió, elegir Wi-Fi o cargador, tocar activar, mostrar la notificación persistente, interrumpir el router o la alimentación, restablecerla, dejar que suene la alarma y apagarla.