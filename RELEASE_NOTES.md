# Terminal Spartan117x + Shizuku - v0.118.0-spartan117x (versionCode 146)

Fork de Termux (`0.118.0-spartan117x`, `versionCode 146`, `minSdk 24` / Android 7+) mantenido por **Spartan117x**, conservando el paquete `com.termux` para compatibilidad completa con Termux:API, Termux:Boot y Termux:Widget.

## Novedades principales

- **Integracion con Shizuku y `rish` (uid 2000 sin root)**
  - Declaracion de `rikka.shizuku.ShizukuProvider` y permisos Shizuku en el manifiesto.
  - Nueva seccion **Ajustes > Shizuku** para consultar el estado del servidor, estado del permiso, solicitar autorizacion y abrir Shizuku.
  - Instalacion automatica de `$PREFIX/bin/rish` y `$PREFIX/tmp` desde la primera ejecucion, ejecutando comandos con privilegios `shell` (`uid 2000`) mediante el puente local de la app.

- **Panel All in One**
  - Acceso directo desde el boton **All in One** en la barra superior de la terminal y en el menu lateral.
  - Monitoreo en vivo de nivel de bateria, temperatura y grafica de historial de 24 horas (registro continuo en segundo plano con poda automatica y tope de 288 muestras / 24 horas).
  - Lectura de ubicacion (`fused`, red y GPS), sensores disponibles y estado/SSID de Wi-Fi.
  - Controles rapidos para arrancar/detener servidores locales (puertos 8080, 8081, 8082), alerta de bateria al 20% y captura de foto con notificacion.
  - Tarjeta de carga del sistema (`loadavg` y uso de CPU) mediante Shizuku cuando el servidor esta activo.

- **Compatibilidad con Termux:API Spartan117x**
  - Reenvio de intents `com.termux.service_api` hacia `com.termux.api/.TermuxApiReceiver` para compatibilidad con `termux-battery-status` y demas comandos de la API.

## Instalacion

- Descarga la APK correspondiente a la arquitectura de tu dispositivo (`arm64-v8a` para la mayoria de telefonos modernos, o `universal` si no estas seguro).
- Si tienes instalada una version oficial de Google Play / F-Droid con distinta firma, realiza primero un respaldo de `home` y `usr`, desinstala la version anterior e instala esta APK.
- Para usar `rish`, instala la app oficial de Shizuku (`moe.shizuku.privileged.api`), inicia su servidor y concede el permiso en **Ajustes > Shizuku**.

## Creditos

- Basado en el proyecto original **Termux** (`termux/termux-app`), distribuido bajo licencia GPLv3.
- Integracion de privilegios `shell` mediante **Shizuku** (`RikkaApps/Shizuku`).
- Adaptacion y mantenimiento: **Spartan117x**.
