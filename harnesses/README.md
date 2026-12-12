# Arneses Java

Ejecuta `./harnesses/run-harnesses.sh` desde cualquier carpeta si el JDK 17 o posterior está en el `PATH`.

- `ProjectHarness`: codifica y recupera sprites, tiles con fricción, tablas, eventos y formatos anteriores.
- `RuntimeHarness`: ejecuta eventos, condiciones, lectura de datos, inventario, guardado automático, cambios de escena, entidades creadas/eliminadas e interacción con copias.
- `RomHarness`: comprueba encabezado GBA, mapas, escenas, transiciones, bytecode dinámico, música multicanal, combate y serialización numérica.
- `PixelGridHarness`: comprueba el umbral táctil, el arrastre desde la posición inicial y el ajuste a los límites de la escena.
- `CCompletionHarness`: comprueba directivas `#include`, cabeceras del SDK/proyecto, firmas insertables, símbolos de proyecto y el filtrado dentro de comentarios/cadenas.
- `CBlockHarness`: prueba el árbol anidado, serialización v23 y lectura v22/v19/v18, funciones visuales propias con parámetros/retorno, firmas y entradas de llamada C tipadas, arrays enteros y de estructuras con índices seguros, bucles for en ambos sentidos, expresiones acotadas y la integración de archivos C/cabeceras con el C generado.

- `run-firered-map-catalog-harness.sh`: catálogo y consulta de destinos de salida. La consulta distingue destinos estáticos, dinámicos, indefinidos y no resolubles. No ejecuta scripts, no simula el movimiento y no habilita ediciones. Las pruebas sintéticas incluyen tablas truncadas y solapadas, dos accesos en la misma casilla y la comprobación de identidad y cancelación del cuadro de inspección. La ruta pública exige la copia exacta de Rojo Fuego USA Rev 1.

La prueba de preflight de redirección de accesos genera un BPS solo a partir
de una ROM sintética creada por el arnés. Permite una ranura fija y un
destino con coordenadas válidas; rechaza propietarios compartidos y
solapamientos con otras estructuras conocidas del catálogo. Al reproducir
el BPS, solo cambian los tres bytes del destino. No prueba que alterar una
salida comercial conserve la progresión, el regreso, los scripts ni el
guardado durante el juego. No habilita la edición en Studio.

Estos arneses comprueban modelo y lógica Java. Para ejecutar el runtime ARM de la ROM con mGBA, usa `./harnesses/run-mgba-rom-harness.sh`; este genera y prueba diez ROMs separadas. `./harnesses/run-mgba-c-project-harness.sh` prueba además un proyecto C normal y una ROM compilada desde los bloques: asignación/liberación/reasignación del heap, coalescencia, VFS SRAM con listado, rutas inválidas y persistencia tras reset, tareas cooperativas (pause/resume/finish y spawn diferido), campos de estructuras por índice con límites, función visual con resultado, dibujo de interfaz en VRAM, botón, navegación y trazas.
