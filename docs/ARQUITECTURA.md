# Arquitectura

## Módulos

`core` es Java estándar y no depende de Android. `GameProject` contiene escenas, objetos, eventos y tablas de datos. `ProjectCodec` guarda y abre el formato JSON versionado `.gba-project`; `ProjectValidator` revisa los límites del proyecto.

`GbaRomExporter` escribe el encabezado GBA, inserta el runtime ARM7TDMI generado desde `core/src/main/gba/engine.c` y serializa hasta 64 escenas. El runtime dibuja la escena inicial, mueve el primer héroe con la cruceta y activa las transiciones Interactuar → Cambiar de escena al pulsar A sobre un portal. Los objetos llevan píxeles 8×8 4bpp que el runtime dibuja en modo 3 con transparencia.

`app` presenta el editor Android. **Probar** compila el proyecto en memoria y ejecuta esa ROM con el núcleo mGBA fijado como submódulo, igual que la exportación `.gba`. `GbaEmulatorView` mueve el núcleo en un hilo de fondo, muestra los cuadros a 240 × 160, transmite botones y entrega el audio emulado a `AudioTrack`.

El editor permite dibujar sprites 8×8 con una paleta compartida de 16 colores y transparencia. `ProjectCodec` los guarda en el `.gba-project` y `GbaRomExporter` los incorpora empaquetados a la ROM; los proyectos v2 se migran al abrirlos con sprites de base. Todavía no compila mapas de tiles, colisiones, físicas, animaciones, audio del juego ni guardado. Entre las acciones del editor, por ahora solo las transiciones de portal se ejecutan en la ROM. `getExportWarnings` presenta las funciones que se omitirán. Las tablas y eventos siguen en el `.gba-project`.

`UpdateChecker` consulta los releases y tags públicos de GitHub. El workflow `android-release.yml` compila y publica un APK para cada tag `vMAJOR.MINOR.PATCH`; obtiene el submódulo de mGBA y compila el runtime GBA con NDK LLVM.

El workflow firma intencionalmente con la clave debug versionada en `signing/gba-studio-debug.keystore`, alias y contraseñas estándar `androiddebugkey`/`android`, para mantener la identidad entre releases. La clave privada queda publicada en el repositorio: cualquiera con acceso puede firmar otra APK con esa identidad. Es una clave de desarrollo, no apta para Google Play. Las APK de `v0.2.0` y `v0.3.0` salieron con certificados debug efímeros distintos; Android requiere reinstalarlas para pasar a la identidad persistente.

## Estilo visual

La app arranca sin proyecto abierto. Crear juego vacío entra directamente a una escena sin objetos ni datos; la galería de plantillas es opcional. Las cinco secciones del editor tienen navegación fija. El lienzo bloquea la intercepción táctil al empezar un arrastre, evitando que el scroll padre robe el gesto.

La interfaz usa Press Start 2P, una paleta índigo, turquesa y ámbar y marcos de píxel. El lienzo editable muestra una cuadrícula de 8 × 8 y conserva la proporción 240 × 160. La vista «Probar» no usa ese lienzo: muestra los píxeles que produjo mGBA al ejecutar la ROM.

## Verificación sin Android

`RomHarness` comprueba el encabezado, logo, runtime, escenas y tabla de transiciones. `MgbaRomHarness.c` arranca esa ROM en el núcleo mGBA de escritorio, comprueba los píxeles, mueve al héroe y verifica la transición al pulsar A. `harnesses/run-mgba-rom-harness.sh` ejecuta ambas partes.

La app no incorpora BIOS ni ROM comercial. El arranque omite la BIOS y mGBA ejecuta el código de la ROM con su implementación de hardware GBA.
