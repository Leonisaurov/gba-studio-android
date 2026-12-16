# Arneses Java

Ejecuta `./harnesses/run-harnesses.sh` desde cualquier carpeta si el JDK 17 o posterior está en el `PATH`.

- `ProjectHarness`: codifica y recupera sprites, tiles con fricción, tablas, eventos y formatos anteriores.
- `RuntimeHarness`: ejecuta eventos, condiciones, lectura de datos, inventario, guardado automático, cambios de escena, entidades creadas/eliminadas e interacción con copias.
- `RomHarness`: comprueba encabezado GBA, mapas, escenas, transiciones, bytecode dinámico, música multicanal, combate y serialización numérica.
- `PixelGridHarness`: comprueba el umbral táctil, el arrastre desde la posición inicial y el ajuste a los límites de la escena.
- `CCompletionHarness`: comprueba directivas `#include`, cabeceras del SDK/proyecto, firmas insertables, símbolos de proyecto y el filtrado dentro de comentarios/cadenas.
- `CBlockHarness`: prueba el árbol anidado, serialización v23 y lectura v22/v19/v18, funciones visuales propias con parámetros/retorno, firmas y entradas de llamada C tipadas, arrays enteros y de estructuras con índices seguros, bucles for en ambos sentidos, expresiones acotadas y la integración de archivos C/cabeceras con el C generado.

Estos arneses comprueban modelo y lógica Java. Para ejecutar el runtime ARM de la ROM con mGBA, usa `./harnesses/run-mgba-rom-harness.sh`; este genera y prueba diez ROMs separadas. `./harnesses/run-mgba-c-project-harness.sh` prueba además un proyecto C normal y una ROM compilada desde los bloques: asignación/liberación/reasignación del heap, coalescencia, VFS SRAM con listado, rutas inválidas y persistencia tras reset, tareas cooperativas (pause/resume/finish y spawn diferido), campos de estructuras por índice con límites, función visual con resultado, dibujo de interfaz en VRAM, botón, navegación y trazas.

Para la muestra de terreno, ejecuta `./harnesses/run-map-collision-policy-harness.sh`.
Prueba que las dos casillas válidas de una franja se guardan como un único
cambio, y que un bloqueo que corta la salida no cambia nada. El BPS se aplica
a un mapa sintético no arrancable: la prueba comprueba los dos bytes que cambian,
rechaza una base distinta y limpia los archivos temporales. No necesita una ROM
comercial ni modifica una copia del juego.

En **Muestra de terreno**, después de simular un cambio válido, **Exportar
muestra (.zip)** prepara juntos `terreno-base.bin` y `terreno.bps`. La base
es un mapa de laboratorio, no una ROM arrancable. El arnés abre el mismo
ZIP que prepara la interfaz y reaplica su BPS a los bytes del archivo base.

También puedes tocar casillas de la cuadrícula para marcarlas o desmarcarlas.
La simulación comprueba la selección completa junto con lo que ya estaba en
el borrador. Las casillas protegidas y los cortes de ruta se rechazan sin
cambiar el borrador; **Deshacer simulación** revierte un grupo aceptado.

## Muestras de onda modificadas con BPS

`run-studio-sample-pcm.sh` genera una ROM propia y un BPS para cambiar
la frecuencia y la duración de una muestra sin tocar la onda ni el
botón. Compila primero el motor con `tools/build-gba-engine.sh`.
Con `MGBA_SRC` y `MGBA_BUILD` de mGBA 0.10.5 fijado, el arnés
comprueba PCM del canal 3, cambio de flancos y duración, silencio
del botón alternativo y rechazo de la comparación base contra base.
No usa una ROM externa.

## Umbrales de scripts propios modificados con BPS

`StudioRomDialogueHarness` prueba los seis comparadores de saltos condicionales
en ambos formatos del compilador (destinos de pasos 1–32 y 33–128). Solo
admite saltos hacia delante y bloques compuestos por operaciones aritméticas
y comparaciones reconocidas; un paso no reconocido oculta el bloque completo.
La fila de umbral cambia únicamente el valor numérico con signo. La fila
de destino cambia únicamente la posición codificada, mantiene la variable,
el comparador y el activador, y no puede cruzar formatos. No se aplica a
scripts de ROMs comerciales.

`run-studio-movement-native.sh script-comparison` usa mGBA para pulsar B y
luego SELECT en una ROM propia: el umbral original da rojo y el BPS da verde.
Requiere `MGBA_SRC` y `MGBA_BUILD`; una ROM que no cambió debe fallar.

`run-studio-movement-native.sh script-button` comprueba reasignar el
botón de un script visual ya verificado: mGBA abre la escena roja con A
en la ROM base y con Abajo en la copia parcheada. El BPS cambia solo la
máscara del gatillo; no separa cadenas que comparten un botón, ni
reconoce programas con instrucciones o datos desconocidos.

`run-studio-movement-native.sh script-destination` exercises the authored
forward direct-jump editor. It applies the BPS to the exported base, checks
that exactly the target byte changes, and reopens the edited script. The
stock mGBA witness presses B then SELECT: the original jumps over a variable
assignment and reaches the red scene, while the edited jump reaches the
assignment and the green scene. Self/backward/out-of-range targets and
noncanonical reserved bytes disable the script's editing entries. This
does not recognize or edit scripts imported from retail ROMs.


`run-studio-movement-native.sh script-conditional-target` comprueba un salto
condicional tomado en un juego propio. B y SELECT van a la escena roja con
el destino original (paso 33) y a la verde con el BPS (paso 32). El
editor recodifica automáticamente la instrucción al cruzar ese límite sin
desplazar el resto del script. El arnés JVM cubre los seis comparadores
en ambos sentidos y combina destino, operador y umbral en ambos órdenes
de edición, verificando todos los bytes y conservando la ROM base.

`run-studio-movement-native.sh script-arithmetic-mode` comprueba con mGBA
un cambio de ADD a SET dentro de un script propio. B y SELECT van a la escena
roja antes y a la verde después; el BPS solo cambia el opcode. En JVM se
prueban las cinco operaciones, el operando con signo, restauración y deshacer,
y se rechaza la división por cero incluso al cambiar de operación.

`run-studio-movement-native.sh script-comparator` comprueba con mGBA
el cambio de ≥ a < en un salto de script propio: B y SELECT van a la
escena roja antes y a la verde después. El BPS solo cambia el selector
del comparador, sin tocar el umbral, destino ni variable. En JVM se
verifican los seis operadores compactos y amplios, la composición de
operador/umbral con destino en ambos órdenes y restauración/deshacer.

`run-studio-movement-native.sh script-flag` prueba cambiar de Apagada a
Encendida en una instrucción `flag` de un script propio. En mGBA, B y SELECT
abren la escena roja con la ROM base y la verde con el BPS. El arnés JVM
comprueba el BPS de un byte también en sentido inverso, deshacer y rechazo de
scripts no canónicos, sin modificar la ROM base. No edita scripts de otras ROMs.

`run-studio-movement-native.sh script-give` prueba el cambio de cantidad
de un comando GIVE dentro de un script propio, no de un evento de entrega.
Studio solo ofrece filas cuando reconoce todas las instrucciones y verifica
los nombres ASCII de los objetos y sus claves en el sufijo en el orden de
las entregas. En mGBA, el inventario muestra `POCION X2` frente a
`POCION X7`, sin diferencias fuera del número. El arnés JVM prueba dos
entregas en un solo BPS, deshacer y los casos de rechazo, sin tocar
etiquetas, condición ni ROM base.

`run-studio-movement-native.sh script-give-name` prueba cambiar una entrega
dentro de un script propio a otro nombre del mismo ancho.
Compara el inventario de mGBA (`POCION X2` → `BOCION X2`) y conserva el resto
de la imagen, incluidos la segunda entrega y los cuadros previos. El BPS
cambia solo la clave y el texto de este paso; la cantidad puede editarse por
separado en ambos órdenes. No renombra el objeto en otros eventos.

`run-studio-movement-native.sh script-give-resize` cambia el ancho del nombre
de una entrega y recompone solo el sufijo de nombres del evento. En mGBA,
`POCION X2, BOLSA X3` pasa a `ORBE X2, BOLSA X3`, con los dos contadores
intactos. JVM prueba alargar y acortar ambos nombres, el presupuesto
compartido de los terminadores y el rechazo de borradores obsoletos.

`run-studio-movement-native.sh script-scene` prueba cambiar el destino de
`scene` dentro de un script propio, distinto de un salto entre
instrucciones o de un evento de cambio de escena. Solo ofrece destinos con
personaje inicial y posición válidos. B abre la escena roja con la ROM
base y la verde con el BPS; SELECT no cambia la escena. El arnés JVM
verifica el cambio de un byte, su composición con la edición de otro
operando y rechazo de destinos y campos inválidos.

`run-studio-movement-native.sh script-move` prueba el desplazamiento
relativo `move` dentro de un script propio, distinto del evento de
movimiento. Los dos ejes usan bytes con signo (−128–127); la edición
mantiene el objeto, la condición y el disparador. El arnés JVM verifica
los límites y rechaza instrucciones no reconocidas y objetos inválidos.
En mGBA, la decoración de 8×8 aparece en (64,44) en la base y en (88,8)
con el parche, sin cambios fuera de los rectángulos esperados.

`run-studio-movement-native.sh script-setpos` prueba la posición
absoluta `setpos` de una decoración dentro de un script propio. La
posición debe dejar el objeto entero dentro del mapa. El BPS mantiene
coherentes las coordenadas completas y su copia de bytes bajos. El
arnés JVM prueba coordenadas superiores a 255 en ambos ejes y se
rehúsa a editar un script con ambas copias en desacuerdo. En mGBA, el
objeto de 8×8 cambia de (64,44) a (88,8) sin afectar otros píxeles.

`run-studio-movement-native.sh script-spawn` comprueba la posición de
la copia creada por `spawn` en un script propio. La plantilla permanece
en su lugar: solo cambian las coordenadas donde aparece la copia.
El BPS conserva el destino dentro del mapa, mantiene coherentes ambos
campos de coordenadas y no toca la ROM base. El arnés JVM cubre las
coordenadas superiores a 255 y rechaza plantillas o campos inválidos.

`run-studio-movement-native.sh script-toggle` cambia una bandera fija
Encendida a Alternar dentro de un script propio. En mGBA, cero, una
y dos pulsaciones de B dan apagada, encendida y apagada con el parche;
la base queda encendida tras la segunda pulsación. El BPS cambia solo
el opcode y el valor, sin perder la identidad de la bandera. El arnés
JVM también verifica deshacer, reversión exacta y entradas no canónicas.

### Authored music playback in BPS

`run-studio-music-playback-pcm.sh` uses the same pinned mGBA build and variables
as `run-studio-score-pcm.sh`. It verifies all channel/repeat transitions with
and without a signed condition, exact single-byte BPS patching, undo, and
rejection of opaque or multi-score scenes. The native witness compares a
one-shot score on channel 1 with the same score looping on channel 2.

### Focused native replay

With the same matching `MGBA_SRC` and `MGBA_BUILD` as CI,
`bash harnesses/run-studio-rom-terrain-mgba.sh --assembly` checks only
imported ASM-to-BPS replay, and `--terrain-transforms` checks map-region
exchange and reflection on ROMs created by Studio. Both include their
original-ROM negative controls and do not need a retail ROM. The options
are for machines with limited temporary space; use the no-option command
for the full native gate.

`run-studio-sample-pcm.sh --waveform-only` checks a BPS edit to the 32
four-bit samples of a Studio-authored sound. It verifies exact ROM bytes
locally, then runs the original and patched event in pinned mGBA. In each
active frame, the test compares the channel-3 uploaded bank nibble by nibble,
allowing the cyclic rotation of the playback cursor. An unchanged ROM and
the wrong button are controls. This measures what the game put in the
uploaded bank, not rendered PCM or physical hardware. The ordinary full
runner adds this check without removing the separate PCM measurements.

The Studio-authored conditional branch editor can review the operator,
threshold and destination together. Its host checks cover one-step undo,
restoring the original, stale reviews and exact BPS round trips across compact
and wide targets. The `script-conditional-target` mGBA fixture uses the same
grouped draft action to switch the scene revealed by the script.
