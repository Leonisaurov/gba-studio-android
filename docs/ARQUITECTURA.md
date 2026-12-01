# Arquitectura

## Módulos

`core` es Java estándar y no depende de Android. `GameProject` contiene escenas, objetos, eventos y tablas de datos. `ProjectCodec` guarda y abre el formato JSON versionado `.gba-project`; `ProjectValidator` revisa los límites del proyecto.

`GbaRomExporter` escribe el encabezado GBA, inserta el runtime ARM7TDMI generado desde `core/src/main/gba/engine.c` y serializa hasta 64 escenas. El runtime dibuja el mapa de tiles, mueve el primer héroe con la cruceta, bloquea el paso en tiles sólidos/plataformas, muestra diálogos, ejecuta eventos de botón e interacción y cambia de escena. Los objetos y tiles llevan píxeles 8×8 4bpp con transparencia.

`app` presenta el editor Android. **Probar** compila el proyecto en memoria y ejecuta esa ROM con el núcleo mGBA fijado como submódulo, igual que la exportación `.gba`. `GbaEmulatorView` mueve el núcleo en un hilo de fondo, muestra los cuadros a 240 × 160, transmite botones y entrega el audio emulado a `AudioTrack`.

El editor guarda un atlas de hasta 64 tiles 8×8 y un mapa de 30×20 celdas por escena. El runtime dibuja los tiles antes que los objetos y usa su bandera sólida para detener el movimiento del primer héroe. Los proyectos conservan el control cenital; el Héroe puede activar gravedad, salto, aceleración y frenado de plataformas, con plataformas de un solo sentido. Cada objeto admite dos sprites extra para el ciclo de caminata. Eventos actuales: diálogos, cambiar de escena, mover objetos, tonos GBA, secuencias musicales, muestras de onda, banderas/variables y `SAVE_GAME`. La música codifica hasta 21 notas y duraciones en el espacio de datos del evento, y el runtime secuencia el canal cuadrado 1 en VBlank. La muestra almacena 32 nibbles y se reproduce mediante el canal de onda 3. Guardar escribe un bloque de 272 bytes en la SRAM de 32 KiB: firma, checksum FNV-1a, índice de escena, posición del primer héroe y hasta 32 valores con clave hash. Al arrancar, el runtime valida el checksum y restaura la escena, el héroe y esos valores; un bloque inválido vuelve a la escena inicial. El guardado requiere un evento explícito. Faltan bucles y pistas simultáneas, ramas condicionales, autosave, inventario, combate y carga de tablas de datos. `getExportWarnings` presenta las funciones que se omitirán. El proyecto conserva todos los bloques en `.gba-project`.

`UpdateChecker` consulta los releases y tags públicos de GitHub. El workflow `android-release.yml` compila y publica un APK para cada tag `vMAJOR.MINOR.PATCH`; obtiene el submódulo de mGBA y compila el runtime GBA con NDK LLVM.

El workflow firma intencionalmente con la clave debug versionada en `signing/gba-studio-debug.keystore`, alias y contraseñas estándar `androiddebugkey`/`android`, para mantener la identidad entre releases. La clave privada queda publicada en el repositorio: cualquiera con acceso puede firmar otra APK con esa identidad. Es una clave de desarrollo, no apta para Google Play. Las APK de `v0.2.0` y `v0.3.0` salieron con certificados debug efímeros distintos; Android requiere reinstalarlas para pasar a la identidad persistente.

## Estilo visual

La app arranca sin proyecto abierto. Crear juego vacío entra directamente a una escena sin objetos ni datos; la galería de plantillas es opcional. Las seis secciones del editor tienen navegación fija. El lienzo bloquea la intercepción táctil al empezar un arrastre o una pincelada de tiles, evitando que el scroll padre robe el gesto.

La interfaz usa Press Start 2P, una paleta índigo, turquesa y ámbar y marcos de píxel. El lienzo editable muestra una cuadrícula de 8 × 8 y conserva la proporción 240 × 160. La vista «Probar» no usa ese lienzo: muestra los píxeles que produjo mGBA al ejecutar la ROM.

## Verificación sin Android

`RomHarness` comprueba el encabezado, logo, runtime, atlas, mapas, escenas, transiciones, eventos, tonos, secuencias, muestras y fotogramas compilados. `MgbaRomHarness.c` valida diálogos, movimiento, colisión y transiciones. `MgbaPhysicsHarness.c` ejecuta otra ROM en mGBA para verificar caída, aterrizaje, salto y animación caminando. `MgbaSaveHarness.c` reinicia la ROM en mGBA para comprobar escritura/lectura de SRAM, escena, posición, valores y rechazo de checksum dañado. `MgbaAudioHarness.c` lee muestras PCM del núcleo mGBA y confirma que las secuencias, tonos y muestras activan los canales GBA. `harnesses/run-mgba-rom-harness.sh` ejecuta los cuatro escenarios.

La app no incorpora BIOS ni ROM comercial. El arranque omite la BIOS y mGBA ejecuta el código de la ROM con su implementación de hardware GBA.
