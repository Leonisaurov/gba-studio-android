# Arquitectura

## Módulos

`core` es Java estándar y no depende de Android. `GameProject` contiene escenas, objetos, eventos y tablas de datos. `ProjectCodec` guarda y abre el formato JSON versionado `.gba-project`; `ProjectValidator` revisa los límites del proyecto.

`GbaRomExporter` escribe el encabezado GBA, inserta el runtime ARM7TDMI generado desde `core/src/main/gba/engine.c` y serializa hasta 64 escenas. El runtime dibuja el mapa de tiles, mueve el primer héroe con la cruceta, bloquea el paso en tiles sólidos/plataformas, muestra diálogos, ejecuta eventos de botón e interacción y cambia de escena. Las 128 entidades activas se alojan en EWRAM para conservar libre la pila pequeña de IWRAM. Los objetos y tiles llevan píxeles 8×8 4bpp con transparencia.

`app` presenta el editor Android. **Probar** compila el proyecto en memoria y ejecuta esa ROM con el núcleo mGBA fijado como submódulo, igual que la exportación `.gba`. `GbaEmulatorView` mueve el núcleo en un hilo de fondo, muestra los cuadros a 240 × 160, transmite botones y entrega el audio emulado a `AudioTrack`.

El editor guarda un atlas de hasta 64 tiles 8×8 y un mapa 30×20 por escena. El bit 0 de `TileData.flags` indica colisión; los bits 1–3 codifican fricción (0–4). El runtime usa esa fricción para desacelerar el héroe en modo plataformas. Hay control cenital y física de plataformas con gravedad, salto, aceleración y plataformas unidireccionales. Cada objeto admite dos fotogramas compartidos y el Héroe tres sprites opcionales (arriba/izquierda/derecha) además de la pose base frontal. Una pose direccional personalizada queda estática durante el movimiento; el exportador lo advierte si se combinaron fotogramas compartidos.

Los eventos se serializan en bloques de 272 bytes: trigger, acción, botón/objetos/escena, condición y valores; los 256 bytes finales alojan texto, forma de onda, secuencia o hasta 32 instrucciones de bytecode de ocho bytes. Las condiciones usan hash FNV-1a de banderas, variables o nombres de objeto. Las seis comparaciones numéricas guardan el límite con signo en los primeros dos bytes de datos. Un menú codifica la pregunta y hasta tres opciones como cadenas ASCII terminadas en cero; `valueX` guarda el número de opciones y la clave de condición identifica su variable de resultado. Tras elegir, el runtime persiste 1–3 o 0 y continúa los bloques restantes del mismo disparador, con autosave cuando está activo.

El intérprete de scripts comparte instrucciones entre `GameRuntime` y ARM7TDMI: aritmética entera con saturación a 16 bits, banderas, cantidades de inventario, movimiento y posición de objetos, crear copias con `spawn`, quitar la copia más reciente con `remove`, saltos con seis comparadores y transición por nombre o ID de escena. Una entidad dinámica conserva el índice de su plantilla para resolver colisiones e interacciones; cada escena admite como máximo 128 entidades. Las etiquetas no consumen instrucciones. El intérprete limita cada activación a 64 pasos para contener bucles; una comparación numérica externa ocupa dos bytes del bloque, por lo que ese evento admite hasta 31 instrucciones. Los nombres de objetos y escenas se resuelven contra el proyecto antes de exportar. El menú, el código, las variables y el contenido del proyecto se mantienen independientes del género. Los scripts no ejecutan C arbitrario ni sustituyen a toolchains nativos. Eventos apoyados también incluyen combate simple, leer campos numéricos de tablas, efectos de sonido y guardado. Las dos secuencias musicales admiten hasta 21 notas cada una, 20 con comparación numérica, loops y canales cuadrados simultáneos; tonos usan canal 1 y muestras de 32 nibbles usan canal 3. La ROM se reserva en 4 MiB para este formato.

Guardar escribe un bloque de 272 bytes en la SRAM de 32 KiB: firma, checksum FNV-1a, índice de escena, posición del primer héroe y hasta 32 valores con clave hash. `SAVE_GAME` lo escribe bajo demanda; `ENABLE_AUTOSAVE` lo actualiza después de acciones y movimiento. El runtime valida el checksum al arrancar y restaura el estado; un bloque dañado vuelve a la escena inicial. Las tablas completas siguen en `.gba-project`; solo los campos numéricos referenciados por `SET_VARIABLE_FROM_TABLE` se compilan. `getExportWarnings` avisa de acciones no compatibles o límites de contenido.

`UpdateChecker` consulta los releases y tags públicos de GitHub. El workflow `android-release.yml` compila y publica un APK para cada tag `vMAJOR.MINOR.PATCH`; obtiene el submódulo de mGBA y compila el runtime GBA con NDK LLVM.

El workflow firma intencionalmente con la clave debug versionada en `signing/gba-studio-debug.keystore`, alias y contraseñas estándar `androiddebugkey`/`android`, para mantener la identidad entre releases. La clave privada queda publicada en el repositorio: cualquiera con acceso puede firmar otra APK con esa identidad. Es una clave de desarrollo, no apta para Google Play. Las APK de `v0.2.0` y `v0.3.0` salieron con certificados debug efímeros distintos; Android requiere reinstalarlas para pasar a la identidad persistente.

## Estilo visual

La app arranca sin proyecto abierto. Crear juego vacío entra directamente a una escena sin objetos ni datos; la galería de plantillas es opcional. Las seis secciones del editor tienen navegación fija. El lienzo bloquea la intercepción táctil al empezar un arrastre o una pincelada de tiles, evitando que el scroll padre robe el gesto.

La interfaz usa Press Start 2P, una paleta índigo, turquesa y ámbar y marcos de píxel. El lienzo editable muestra una cuadrícula de 8 × 8 y conserva la proporción 240 × 160. La vista «Probar» no usa ese lienzo: muestra los píxeles que produjo mGBA al ejecutar la ROM.

## Verificación sin Android

`RomHarness` comprueba encabezado, runtime, atlas, mapas, escenas, transiciones, bytecode y campos numéricos. `MgbaRomHarness.c` prueba diálogos, movimiento, colisión y transiciones. `MgbaPhysicsHarness.c` verifica salto, aterrizaje, fricción de superficie y animación. `MgbaSaveHarness.c` reinicia la ROM y confirma escritura/lectura de SRAM y rechazo de checksum dañado. `MgbaAudioHarness.c` recoge PCM de dos pistas simultáneas con repetición, tono y muestras. `MgbaSystemsHarness.c` ejecuta bytecode real en mGBA y comprueba variables, objetos dinámicos, tablas, inventario, combate y autosave. `harnesses/run-mgba-rom-harness.sh` ejecuta las cinco ROMs.

La app no incorpora BIOS ni ROM comercial. El arranque omite la BIOS y mGBA ejecuta el código de la ROM con su implementación de hardware GBA.
