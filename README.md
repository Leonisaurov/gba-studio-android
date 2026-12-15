# GBA Studio

Editor Android en español para crear juegos originales de Game Boy Advance. Un proyecto vacío abre una escena vacía; las plantillas de género son opcionales. **Explorar proyectos de ejemplo** ofrece 14 proyectos completos y editables de mapas grandes, física, arte animado, tablas, combate, eventos, código C, bloques, depuración, ventanas, audio y SRAM. Cada uno abre como una copia independiente. Los proyectos se guardan como `.gba-project` y se pueden volver a abrir en la app.

## Abrir una ROM existente

El inicio distingue **Crear juego vacío**, **Abrir archivo de proyecto**
y **Abrir ROM (.gba)**. El último abre el modo de fangames en el mismo
GBA Studio. No convierte una ROM a un archivo de proyecto ni reemplaza el
compilador C o el editor de bloques.

En esta rama de desarrollo, el perfil de **Pokémon Rojo Fuego USA,
revisión 1** tiene tres herramientas separadas. Todas dejan intacta la
ROM base:

- **Nuevo nombre** modifica una entrada de la tabla de especies y exporta
  un BPS.
- **Vista previa del mapa** muestra el dormitorio de Pueblo Paleta.
  Allí puedes bloquear varias casillas aptas en un borrador y exportarlas
  en un solo BPS. El editor protege accesos y eventos y rechaza un
  borrador que aísle zonas que antes eran transitables.
- **Explorar mapas** permite consultar 425 mapas y 309 diseños, seguir
  las conexiones registradas y examinar terreno y eventos. El catálogo
  es de solo lectura: inspeccionar un mapa no significa que pueda editarse.

La app verifica la identidad completa de la ROM antes de habilitar el perfil.
**Ver código ARM/Thumb** muestra instrucciones y destinos reconocidos sin
ejecutarlos. No reconstruye el C original ni convierte una ROM importada
en un proyecto editable por bloques. Consulta [el alcance y las
pruebas del perfil](docs/rom-editor-profile.md).

En un proyecto de Studio que ya compila, **Exportar → Exportar BPS con
una ROM base** usa la misma compilación que **Exportar ROM**. Si no tienes
una base vinculada, eliges el cartucho de referencia y confirmas su revisión.
El BPS se reaplica y debe reproducir la compilación byte por byte antes de
poder guardarse. Si son idénticas, no se genera un parche. Esto no importa
por sí solo un proyecto C externo con dependencias o herramientas distintas.


## Exportar y probar

**Probar** compila el proyecto en ese momento y entrega los mismos bytes `.gba` al núcleo nativo mGBA que incluye la app. mGBA ejecuta el programa ARM7TDMI real de la ROM, recibe los botones GBA y devuelve imagen y audio emulados. No se usa una escena simulada aparte para la prueba.

El exportador visual genera un encabezado GBA con logo, checksum y vector de entrada, enlaza el runtime ARM7TDMI y empaqueta hasta 64 escenas. Cada script visual admite 128 instrucciones en un bloque de 1024 bytes y hasta 4096 pasos por activación. El runtime mueve al primer Héroe con la cruceta, dibuja cada mapa de tiles y detiene al jugador ante tiles sólidos o plataformas. Ejecuta diálogos, eventos de botón e interacción, movimientos, transiciones, condiciones, variables, inventario/equipo, combate básico, audio, tablas numéricas, scripts y guardados.

La ROM compila sprites y tiles 8×8 con transparencia y una paleta de 16 colores. Cada escena admite mapas de 30×20, 60×40, 120×80 y hasta 240×160 celdas; el tamaño personalizado acepta cualquier ancho y alto dentro de esos límites. Al reducir un mapa se conserva la esquina superior izquierda. Los mapas se empaquetan consecutivamente y ocupan exactamente ancho × alto bytes; los registros de escena mantienen stride fijo y un desplazamiento identifica cada mapa. La cámara visual sigue al Héroe por el mundo. La ROM usa un mínimo de 4 MiB y crece según escenas, mapas y animaciones, hasta el límite GBA de 32 MiB. El Héroe puede usar control cenital o física de plataformas con gravedad, salto, aceleración y plataformas unidireccionales. Cada tile define colisión, fricción de 0 (hielo) a 4 (agarre alto) y rebote de 0 (apagado) a 4 (impulso máximo); cada objeto admite hasta dos fotogramas de caminata compartidos y el Héroe puede tener hasta dos ciclos propios para cada dirección.

Los eventos admiten condiciones por banderas y objetos, variables numéricas (igual, distinto, mayor, menor, al menos y como máximo), menús de 2–3 opciones, botones, diálogos, movimiento, transiciones, guardado y autosave; dar objetos, consumir una unidad y aplicar una suma/resta a una variable, equipar por ranuras nombradas, abrir inventario/equipo y combate por turnos. Al cambiar un objeto equipado, el anterior vuelve al inventario. Un menú usa la cruceta; A guarda la opción 1–3, B guarda 0 y el runtime continúa con los bloques siguientes del mismo disparador. Sus condiciones pueden ramificar ese flujo. «Leer dato» copia a una variable campos numéricos de tablas. Así se pueden expresar reglas compartidas por aventuras, plataformas, RPG y otros géneros sin codificarlas dentro de un solo kit.

La categoría **Lógica y scripts** abre un editor de código para reglas propias: `set`, `add`, `sub`, `mul`, `div`, `flag`, `toggle`, `give`, `move`, `setpos`, `spawn`, `remove`, `scene`, `label`, `jump` y `if ... jump`. Por ejemplo, `spawn Moneda 1200 800` crea una copia del objeto «Moneda» en cualquier coordenada del mundo (hasta 1920×1280 px), y `remove Moneda` quita primero la copia más reciente; el objeto original actúa como plantilla y permanece en la escena. El bytecode conserva ambas coordenadas completas y el runtime las limita al tamaño real del mapa. Las copias usan sus sprites y físicas de plantilla, se dibujan, colisionan y reciben eventos de interacción; la escena admite hasta 128 entidades activas. Cada bloque admite 128 instrucciones dentro de 1024 bytes; una activación puede ejecutar hasta 4096 pasos. Las variables son enteros con signo de 16 bits. El probador mGBA y la ROM exportada ejecutan el mismo bytecode. Cada escena admite 32 bloques; las partidas almacenan hasta 128 valores en SRAM y validan un checksum al restaurarse.

En **Datos**, **Crear / completar catálogo de objetos** prepara campos editables para nombre, descripción, efecto, variable, ranura y estadísticas. Los eventos **Usar objeto** y **Equipar objeto** consultan sus efectos y ranuras por nombre al compilar la ROM. En **Eventos → Tablas de datos**, puedes vincular un campo numérico a una variable o un campo de texto a un diálogo; los valores usados se compilan dentro del evento de ROM.

La pestaña **Código** ofrece dos rutas C con la misma compilación ARM7TDMI y TinyCC: **C fuente** y **Bloques C**. La ruta fuente incluye resaltado, línea actual, números de línea, sangría, pares automáticos y autocompletado contextual: completa directivas y cabeceras reales del SDK, firmas y parámetros de funciones, macros, símbolos y campos de `struct` después de `.` o `->`. Las sugerencias se aceptan con Tab o tocándolas. El análisis en vivo detecta delimitadores y directivas sin pareja, cabeceras que no existen en el SDK, funciones duplicadas, punto de entrada ausente, coma flotante incompatible con ARM7TDMI y llamadas comunes de escritorio; subraya el código afectado y permite saltar a cada archivo y línea. **Bloques C** trae bloques movibles para código de inicio, variables, arrays enteros y de estructuras, campos indexados con límites seguros, dibujo, entrada, condiciones, repetición y bucles for ascendentes o descendentes, trazas y llamadas a SDK o funciones propias; al elegir una firma del SDK o de tus archivos C, presenta cada parámetro en su propio campo con tipo y nombre; acepta hasta 16 argumentos, expresiones, cadenas, punteros y argumentos variables, además de arrastre y controles para reordenar o anidar. Si el área de destino queda fuera de pantalla, toca el hueco anidado y luego la pieza de la paleta. **Ver C** muestra el módulo generado. Los archivos `.h` del proyecto se conectan automáticamente, y los módulos `.c` siguen compilándose junto al programa visual. **Compilar** invoca TinyCC ARM para validar el proyecto; sus errores con ubicación abren el archivo y la línea. **Probar** abre la ROM en el núcleo mGBA e incluye pausa, paso por cuadro, avance de una instrucción ARM7TDMI, breakpoints de PC, lectura de memoria, registros r0–r12/SP/LR/PC/CPSR y consola de depuración: `printf()`/`puts()` escriben stdout, mientras `gba_debug_log()`/`gba_debug_value()` aparecen como trazas. Cada línea incluye el cuadro GBA; puedes filtrar canales, buscar, congelar/seguir, copiar, limpiar y activar el auto-scroll. El historial retiene 512 líneas y avisa si descarta las antiguas. El `stdio.h` del SDK es solo para depuración: sin `FILE`, entrada ni operaciones de archivo; admite formatos enteros y binarios, no flotantes. La ruta C es independiente de la lógica visual por eventos, así sirve para herramientas, interfaces, sistemas operativos experimentales y juegos de distintos géneros. El SDK genera `gba_project_assets.h` con tiles, sprites y escenas; `gba_draw_project_scene()` pinta una escena del editor. También ofrece gráficos 2D, botones, texto, memoria y cuatro slots SRAM de 4,080 bytes con checksum y copia alterna. Es C freestanding para ARM7TDMI: sin FPU, OS ni bibliotecas de escritorio; el `stdio.h` incluido solo imprime en la consola de depuración. El compilador limita a 16 archivos `.c` por ROM; en modo bloques, el C generado usa una de esas unidades, y los headers se incluyen desde los módulos. Cada fuente admite hasta 128 KiB y el proyecto 256 KiB; reserva 192 KiB para globales, 63 KiB para heap y 1 KiB para trazas. La guía completa está en `app/src/main/assets/gba-sdk/README.md`.

Las funciones visuales ahora pueden tener parámetros y devolver valores, así puedes construir utilidades propias y reutilizarlas desde cualquier bloque. El SDK añade primitivas de navegación, ventanas, botones, casillas, etiquetas, separadores y barras de progreso para menús, launchers, herramientas y sistemas de interfaz variados. `gba_set_dma3_fill_enabled(false)` devuelve los rellenos a CPU si tu aplicación necesita tomar DMA3 para su propio subsistema; el arnés ejecuta la ROM C y comprueba la interacción y las funciones en mGBA.

El SDK también ofrece un heap coalescente: `free()` recupera espacio, `realloc()` puede crecer en sitio y `gba_heap_free()`/`gba_heap_largest_free()` permiten vigilar fragmentación. `gba_fs_mount(slot)` convierte un slot SRAM dedicado en un volumen con hasta 32 archivos y 4,080 bytes para datos y directorio; admite rutas absolutas, listado de hijos, borrado y guardado con checksum/copia alterna. Hay ocho tareas cooperativas para dividir una app en callbacks por cuadro; los bloques C actualizan el planificador automáticamente. El compositor presenta cuatro ventanas con foco y orden de apilado, y permite mover, redimensionar, minimizar/restaurar y cerrar cada vista; sus callbacks dibujan de abajo hacia arriba sin reservar otra pantalla completa. Los bloques C incluyen `<stdlib.h>` y el catálogo muestra las funciones del SDK para conectarlas sin escribir las llamadas a mano. El editor visual también declara arrays enteros de 1–4096 elementos (8,192 en total), verifica índices antes de leer/escribir, define estructuras numéricas y colecciones de registros con presupuesto compartido de 32 KiB, y ofrece bucles for con límite exclusivo y paso positivo o negativo.

El audio reproduce tonos, muestras de 32 pasos y dos secuencias musicales simultáneas, cada una de hasta 21 notas (20 cuando tiene una comparación numérica) con opción de repetición. Puedes dibujar poses distintas del Héroe para frente, arriba, izquierda y derecha, con ciclos de caminata separados por dirección. Los combates por tabla ya admiten equipos y varias unidades; aún faltan catálogos de movimientos editables, afinidades y estados, además de reglas de objetivo personalizadas. Las pruebas mGBA cubren ciclos direccionales, límites de pantalla, salto bajo techo, contacto de borde con plataformas y combate por tabla. La app avisa de los bloques no compatibles antes de exportar.

Para editar arte, selecciona un objeto en la escena y abre **Dibujar sprite 8×8**. Toca o arrastra sobre la cuadrícula y elige uno de los 15 colores o transparencia. Los objetos empiezan con un sprite pixelado editable, y el archivo de proyecto conserva los píxeles.

La pestaña **Tiles** permite crear tiles, dibujarlos y ajustar colisión, fricción de suelo y rebote. Elige un tile y pinta o arrastra en el mapa; el borrador limpia celdas. El atlas y los mapas se guardan en el proyecto y se compilan en la ROM.

En **Objetos**, edita el Héroe y activa **Modo plataformas** para configurar velocidad máxima, gravedad, fuerza de salto y aceleración. En **Sprites por dirección** dibuja poses de frente, arriba, izquierda y derecha. **Ciclos de caminata por dirección** añade hasta dos fotogramas para arriba, izquierda y derecha; si no defines uno, se usan los dos fotogramas compartidos.

El runtime usa las reglas de pantalla de GBA de 240 × 160 y ejecuta la escena inicial del proyecto. Los combates por tabla admiten dos equipos y hasta ocho unidades, con selección de unidad, ataque/curación/defensa/espera, IA por fila y persistencia de vitalidad; la primera facción declarada en la tabla es la del jugador. mGBA usa arranque HLE sin incluir una BIOS comercial. No se incluyen ROMs de juegos existentes.

Para guardar automáticamente la escena, posición y estado en SRAM, crea **Al iniciar → activar guardado automático**. También puedes pulsar START en un bloque **Guardar partida** para guardar en un momento concreto.

## Probar la compilación

Con Android SDK, NDK 27.2.12479018, CMake 3.22.1 y Java 21:

```sh
./tools/build-gba-engine.sh
./harnesses/run-harnesses.sh
./harnesses/run-mgba-rom-harness.sh
./harnesses/run-mgba-c-project-harness.sh
./gradlew assembleDebug
```

`run-harnesses.sh` incluye `ExampleProjectHarness` para crear las 14 muestras, comprobar guardado y validación, exportar los proyectos visuales y compilar los bloques C; también cubre completado contextual, diagnósticos, consola y otros sistemas. `run-mgba-rom-harness.sh` exporta diez ROMs y las ejecuta con mGBA. `run-mgba-c-project-harness.sh` compila y convierte las siete muestras C y el proyecto de bloques con TinyCC ARM; además ejecuta con mGBA los proyectos de módulos C y bloques, y comprueba llamadas entre módulos, dibujo, eventos de pulsación única, formato `printf`/`snprintf`/`vprintf`, `puts`/`putchar` y stdout en la consola. No necesitan Android Studio ni un dispositivo Android. La compilación de la app incluye mGBA y TinyCC para ARM64, ARM de 32 bits y x86_64.

APK de depuración: `app/build/outputs/apk/debug/app-debug.apk`.

## Versiones Android

La app consulta al abrir los releases públicos de GitHub. Solo avisa si hay
un release estable nuevo con su APK listo, y desde el aviso se puede abrir
la descarga y confirmar la instalación en Android. Para publicar desde
`main`, ejecutar el workflow **Android release** con el commit exacto
y las versiones aumentadas en `app/build.gradle`. El CI verifica el APK y
su firma, lo carga al borrador y solo entonces publica. Los tags de
release preexistentes siguen siendo compatibles con el flujo anterior.

Las APK de release se firman intencionalmente con la clave Android debug de `signing/gba-studio-debug.keystore` (alias y contraseñas estándar `androiddebugkey`/`android`). La clave privada está versionada deliberadamente para que GitHub Actions firme todas las releases con la misma identidad, sin secretos de firma; cualquier persona con acceso al repositorio puede usarla para firmar otra APK con esa identidad. Es una clave para desarrollo y pruebas, no se debe usar para Google Play ni se considera una identidad de producción. Las releases antiguas `v0.2.0` y `v0.3.0` tienen certificados debug distintos; las siguientes releases mantienen la firma de `v0.4.0`.

## Estructura

- `app/`: interfaz Android, controles táctiles y JNI hacia mGBA.
- `app/src/main/cpp/mgba/`: submódulo oficial mGBA 0.10.5, fijado al commit `26b7884` (MPL-2.0).
- `core/`: modelo del proyecto, formato JSON, validador y exportador de ROM.
- `core/src/main/gba/`: runtime freestanding compilado para ARM7TDMI.
- `harnesses/`: arneses Java y ejecución host del núcleo mGBA.
- `tools/build-gba-engine.sh`: genera el binario del runtime usando NDK LLVM.

Los archivos de licencia de mGBA y TinyCC se incluyen en `app/src/main/assets/licenses/`; las fuentes se distribuyen en sus respectivos directorios. La fuente Press Start 2P incluye su licencia SIL OFL.

## Referencia

Se usó GBA2APK como referencia de alto nivel para la relación entre una app Android, un núcleo nativo y una imagen de juego. Su código, ROM, recursos y assets no se incorporaron. El runtime general de GBA Studio está hecho para proyectos originales y no parte de una ROM Pokémon.

### APKC: prueba conjunta, sin reemplazar tu instalación

La rama de integración permite empaquetar GBA Studio y Abrir ROM con APKC
a partir del APK oficial exacto v0.47.0. La compilación JVM/DEX, recursos y
manifest se rehacen; las tres bibliotecas nativas son las del mismo árbol de
código, comprobadas byte por byte. El perfil de pruebas usa un ID y clave
separados, no incluye red y no actualiza la app pública.

```sh
./harnesses/run-fangame-harness.sh
./harnesses/run-gba-code-inspector-harness.sh
./tools/build-rom-editor-apkc-qa.sh
```

El tercer comando requiere `STUDIO_REFERENCE_APK`, `ANDROID_HOME` y los
parámetros `STUDIO_QA_KEYSTORE`, `STUDIO_QA_KEY_ALIAS`, `STUDIO_QA_KEY_PASS`.
