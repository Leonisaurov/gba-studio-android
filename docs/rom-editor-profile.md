# Rojo Fuego: perfil del editor de ROM

Perfil soportado: **Pokémon Rojo Fuego USA, revisión 1**; código BPRE,
ROM de 16 MiB, revisión de cabecera 1 y SHA-1 completo publicado para la
edición exacta. Coincidir solo con la cabecera no admite una ROM modificada
o traducida. No se incluye una ROM, una lista extraída ni partida alguna.

Se leyó la ROM de prueba de revisión exacta solo localmente, cotejada con
el SHA-1 publicado. Sus 386 registros editables en el offset de archivo
`0x245f50` coinciden byte por byte con los nombres/IDs codificados desde
la referencia fijada de pret. Un ELF local de desarrollo situaba el símbolo
en otro sitio: no debe inferirse el offset retail a partir de un mod.
Son 412 registros de 11 bytes: hasta 10 caracteres de un
byte y un final EOS `FF`. Los IDs 0 y 252–276 no son especies editables;
la última especie real es el ID 411. El editor modifica una entrada, no
reubica la tabla ni agrega especies; no cambia apodos en partidas ni otras
cadenas del juego. Los caracteres disponibles son un subconjunto de la
codificación documentada, con validación local y normalización NFC.

Referencias primarias (revisión fijada de pret):
- [Hash público de la edición](https://github.com/pret/pokefirered/blob/ce6406d8c2eaf46d543c8a2606de0c3cb1951982/firered_rev1.sha1).
- [Definición de la tabla](https://github.com/pret/pokefirered/blob/ce6406d8c2eaf46d543c8a2606de0c3cb1951982/src/data/text/species_names.h).
- [IDs de especies](https://github.com/pret/pokefirered/blob/ce6406d8c2eaf46d543c8a2606de0c3cb1951982/include/constants/species.h).
- [Codificación del motor](https://github.com/pret/pokefirered/blob/ce6406d8c2eaf46d543c8a2606de0c3cb1951982/charmap.txt).

`harnesses/run-fangame-harness.sh` genera la ROM sintética temporalmente con una tabla
isomorfa y otra identidad privada de prueba. Esa identidad no es seleccionable
desde la entrada normal del editor. Prueba cuatro índices (incluidas
fronteras de bloque y de rango), compara la ROM reaplicada byte por byte y
verifica comandos y CRC con un lector mínimo separado. La prueba no
ejecuta el cartucho en un emulador.

Studio uses the independently published
[Rev 1 cartridge SHA-256](https://gbhwdb.gekkio.fi/cartridges/AGB-BPRE-1/fexcollects-1.html)
for admission. Its SHA-1 in the same dump report matches the pret reference;
no ROM, table bytes or private material are required by this documentation.

## Map projection

### Qué se puede inspeccionar y qué se puede editar

En **Editar una ROM → Explorar mapas**, el perfil exacto permite navegar
un catálogo de 425 mapas y 309 diseños. Se puede abrir un mapa por su
grupo e ID, seguir conexiones y accesos registrados, e inspeccionar
eventos y variantes de terreno. Al seleccionar un área, **Terreno del
área** separa las variantes por tile, altura y colisión. Si una variante
aparece más de una vez, se pueden recorrer sus casillas sin salir del
mapa. Esta pantalla es de **solo lectura**; los destinos registrados no
demuestran que se pueda acceder a ellos en todos los estados del juego.

En **Recursos gráficos compartidos** se pueden abrir otros mapas que
apuntan al mismo conjunto de gráficos principal o secundario. Compartir
un conjunto no significa compartir el diseño, verse igual ni estar
conectados dentro del juego.

**Referencias compartidas** abre otros mapas cuyas cabeceras apuntan a la
misma dirección para el descriptor de eventos, el inicio de scripts o el
descriptor de conexiones. Señala si coinciden desde campos de distinto tipo.
No interpreta los scripts ni afirma que ambos mapas ejecuten los mismos eventos.
Una dirección nula o dos contenidos iguales en direcciones distintas no aparecen.

**Listas de conexiones compartidas** compara los rangos de los registros,
no la dirección de la cabecera. Dos mapas pueden compartir la lista
completa o solo parte de sus bytes. El panel distingue ambos casos y
permite abrir el otro mapa en modo de lectura, sin afirmar que se pueda
viajar entre ellos.

**Estructuras de este mapa** muestra qué rangos leyó Studio: cabeceras,
cuadrícula, borde y tablas de eventos reconocidas. Para un script solo
muestra su dirección de inicio: no deduce el tamaño de la rutina, sus
reglas ni su destino. Estos rangos son evidencia de lectura, no una lista
de bytes que se puedan editar ni código fuente recuperado.

**Tablas de eventos compartidas** aparece si los registros de dos mapas
ocupan parte de los mismos bytes. El informe distingue tramos completos
de solapes parciales, e indica las filas implicadas en ambos mapas aunque
sean de tipos diferentes. Solo navega entre mapas del catálogo: no abre
un acceso del juego, no prueba que un evento se ejecute y no permite editar
esos bytes.

**Referencias de script** agrupa por dirección literal los punteros
reconocidos de objetos, disparadores de coordenadas y eventos de fondo.
No cuenta como punteros los IDs de objetos clonados ni los valores de
objetos ocultos. Al marcar un área, filtra las filas visibles y conserva el
recuento de cada dirección en todo el mapa. Las posiciones fuera del mapa
o en terreno sin definir se muestran sin una casilla confirmada. Para un
destino validado, se pueden consultar coincidencias exactas en tablas de
scripts y eventos de otros mapas. Compartir un puntero no significa
ejecutar el mismo evento ni permite editar instrucciones o condiciones.

La edición de colisión de la ROM importada se abre desde **Vista previa
del mapa** y sigue limitada al dormitorio descrito abajo. Los editores
de escenas, diálogos y atlas de las ROM creadas con Studio son una ruta
distinta: sus herramientas no convierten el catálogo importado en un
editor general de Rojo Fuego.

Studio's common canvas can display the literal geometry of the bedroom on
2F in Pallet Town for the exact English FireRed Rev 1 fingerprint above.
This is a 12×9 layout with 16px metatiles, one warp and three background
events. Only the explicit collision edit below is enabled on this preview.

For this one profile a local reference build of pret at
[ce6406d](https://github.com/pret/pokefirered/tree/ce6406d8c2eaf46d543c8a2606de0c3cb1951982)
matched the whole published retail SHA-256. The linked ELF .rodata section
matched the stock ROM span byte for byte. The symbol `gMapGroups` resolved
through group 4, index 1, as listed in `data/maps/map_groups.json`. Both the
layout and event pointers matched their linked symbols. A host check then
imported the authorized ROM and verified the dimensions and event markers
against the pinned source. The app does not ship the ROM bytes or use
search heuristics to enable other revisions.

The optional static preview uses the same canvas and keeps event
markers and cell inspection. Unsupported raster data falls back to the
structural view. The preview depicts only the room's static background, not
sprites, camera movement or a live game frame. The Android build and host
harness use generated fixtures only; the independent mGBA comparison used a
local cartridge copy and did not store or upload game images.

### Multi-cell collision draft (exact Rev 1 bedroom)

In **Editar una ROM → Vista previa del mapa**, tap a floor cell and choose
**Bloquear paso**. Continue selecting cells in the same draft. The colored
overlay shows all queued blocks, and **Deshacer último** rolls back one
change. **Exportar BPS** writes the complete draft through Android's
document picker. Only the collision bit changes; the original remains
untouched. This does not combine collision edits with a species rename.

The exact ROM profile parses each metatile behavior. The edit graph uses
defined, originally passable, ordinary floor (MB_NORMAL) at the entry
elevation. The border, entry, events, special behaviors and their cardinal
approaches stay protected. The whole draft must preserve reachability of
every originally reachable ordinary cell not being deliberately blocked.
This catches two individually safe edits that together cut the only paths.
Export repeats the checks on the original bytes, verifies every preimage,
sorts disjoint changes, and verifies a full BPS replay before replacing
the output. It fails closed for a different ROM, even with the same header.

Run `harnesses/run-fangame-harness.sh /path/to/authorized-rev1.gba` for
the optional exact local check. At an empty draft, 22 bedroom cells are
individually selectable; joint revalidation can reduce that number. The
test verifies a two-cell BPS byte for byte, detects a jointly disconnecting
pair and rejects it without changing an existing output, checks aliases
and leaves the source unchanged. Never send a commercial ROM to hosted CI.

This is a collision-only editor for this one room. The graph is not
game movement emulation or proof for every future story state: directional
warps, scripts, sprites, events, layout size and graphics are not edited.

El inspector también muestra **Patrón de borde**: dimensiones y palabras
de 16 bits de la cuadrícula de borde almacenada en la disposición, en orden
por filas. No son las casillas del mapa ni las salidas hacia otros mapas.
La vista es de solo lectura y no deduce apariencia ni transitabilidad.

Si una cuadrícula de borde y una de terreno se solapan en la ROM, **Borde y
terreno solapados** indica el primer valor compartido en las coordenadas
propias de cada cuadrícula y permite inspeccionar el otro mapa. Advertir de
esta dependencia no autoriza editarla ni implica una conexión en el juego.

**Cuadrículas y eventos solapados** advierte cuando el mismo tramo está
registrado tanto en el terreno o borde como en una tabla de objetos, accesos
o eventos. Indica las celdas y filas afectadas. No ejecuta eventos ni habilita
la edición de esos bytes, incluso si pertenecen al mapa que ya está abierto.

**Conexiones y cuadrículas solapadas** marca los bytes de una tabla de
conexiones que también se usan como terreno o borde. Las filas y celdas
se calculan con la forma real de la cuadrícula. Seleccionar un resultado
abre el otro mapa para inspección; no sigue una conexión del juego ni
autoriza escribir en esos bytes.

**Cabeceras de mapa o disposición y cuadrículas solapadas** señala los
rangos que forman tanto la cabecera de un mapa o su disposición como valores
de terreno o borde. El visor muestra la dirección, cantidad de bytes y
celdas afectadas, en ambos sentidos si pertenecen a mapas distintos. No
deduce que las celdas sean transitables ni permite alterar las cabeceras.

**Cabeceras gráficas, mapas y disposiciones solapados** indica el tramo
exacto compartido con la cabecera de un conjunto gráfico principal o
secundario. Permite revisar el otro mapa desde ambos lados del cruce.
No interpreta los píxeles ni permite editar esos bytes.

Los accesos y referencias de objetos clonados requieren que el origen y el
destino pertenezcan a la misma indexación. Un ID numérico idéntico de otro
catálogo no confirma una ruta ni un acceso entrante. El visor indica cuando
el destino de un acceso corresponde a otro catálogo, sin ofrecer navegación.

## Reflejar el terreno en una ROM creada con Studio

En el editor de terreno, selecciona dos esquinas y elige **Reflejar
izquierda ↔ derecha** o **Reflejar arriba ↔ abajo**. La vista previa muestra
el resultado antes de añadirlo al borrador. Cada reflexión se puede
deshacer en un paso. Studio rechaza toda la operación si una sola casilla
cambia de colisión, fricción o rebote; los objetos no se mueven. El BPS
conserva la ROM base intacta. Esta herramienta no se aplica a Rojo Fuego.

## Copiar el dibujo de un mosaico creado con Studio

En el editor de píxeles del atlas, **Copiar dibujo de otro tile** abre los
mosaicos disponibles con una miniatura. Copia los 64 índices de color,
incluido el transparente, al dibujo que se está editando. Se conserva la
paleta del destino: la misma forma puede verse con otros colores. No se
cambian la física, las celdas del mapa ni el mosaico de origen. Cierra el
editor sin confirmar para descartar la previsualización, o confirma para
añadir el cambio al borrador y poder deshacerlo en un paso. Dentro del
editor de píxeles, **Deshacer** y **Rehacer** recorren los cambios del
dibujo sin tocar otros cambios del borrador. Si vuelves al dibujo inicial,
no hay nada que añadir. El arnés
`run-studio-rom-terrain-mgba.sh --atlas-transforms` verifica el dibujo
exportado con una ROM sintética en mGBA. En **Girar, reflejar o desplazar**
puedes desplazar de forma cíclica o dejar bordes transparentes y recortar
los píxeles que salen. Esto no edita mosaicos importados
de Rojo Fuego.

## Exportar una ventana de la ROM a ensamblador

En **Código de la ROM**, escribe la dirección hexadecimal alineada, selecciona
ARM o Thumb y pulsa **Exportar ASM**. Studio guarda un archivo `.s` local
de hasta 256 filas con el modo, el inicio de la ventana en CPU y ROM, y el
SHA-256 de la ROM original. Los mnemónicos y los saltos directos son
comentarios de una lectura lineal; los bytes, incluso desconocidos o
truncados, se conservan como datos. Esto no identifica rutas ejecutadas,
no recupera C, nombres ni comentarios, y no modifica ni recompila la ROM.
No compartas el archivo si no tienes permiso para redistribuir esos bytes.

El arnés `bash harnesses/run-gba-code-assembly-harness.sh` usa un cartucho
sintético y comprueba que GNU `as` y `objcopy` recuperan exactamente las
ventanas ARM y Thumb de `.rodata.studio_rom`, incluidas filas opacas.

### Revisar y aplicar una edición de bytes como BPS

En la ventana exportada, cambia solo literales hexadecimales de las líneas
`.byte` sin añadir ni quitar valores. En **Código de la ROM → Importar hasta
8 ventanas ASM**, selecciona una o más ventanas a la vez. Studio compara el
SHA-256 exacto, regenera cada ventana, rechaza cambios al resto de los archivos
y muestra los bytes anteriores y propuestos ordenados por dirección. Las
ventanas deben pertenecer a la misma ROM y no pueden solaparse, ni siquiera
en filas no editadas. Se permiten hasta 16 bytes modificados por ventana
fuera de la cabecera;
las filas desconocidas o truncadas no se pueden editar. Antes de guardar,
Studio también rechaza cambios a los límites de instrucciones o que produzcan
una instrucción desconocida. No ejecuta directivas externas ni un ensamblador.

Al confirmar, se genera un único BPS que se reaplica sobre copias privadas
para verificar los bytes. Si falla alguna ventana, no se genera un parche
parcial. Se conservan la ROM y todos los archivos ASM. Que una instrucción
se pueda leer no prueba que sea válida para ese juego, ni que ese tramo se
ejecute; el parche no es una traducción ni recupera el código fuente.

La vista **Código de la ROM** muestra también la dirección y el valor de
las cargas literales de palabra relativas a PC que reconoce en ARM y Thumb.
Solo lee palabras alineadas, completas y dentro de la ROM. Un dato mostrado
no se interpreta como puntero, instrucción ni código fuente. Esta anotación
no modifica el formato de las ventanas ASM ni los permisos de edición.

**Seguir salto directo** abre un destino dentro de la ROM en el modo ARM
o Thumb indicado por la instrucción. El menú corresponde a la ventana que
se está mostrando. No ofrece saltos indirectos ni destinos en medio de
una instrucción de varios bytes que ya aparece en esa ventana. Puedes leer
el destino aunque esté fuera de la ventana actual; eso no implica que el
juego llegue a ejecutarlo.

**Volver** restaura la dirección y el modo de la última ventana leída,
hasta 16 pasos dentro de la sesión. Una dirección incompleta o fuera del
archivo no sustituye la vista anterior ni consume un paso. El historial
se pierde al cerrar el visor y no afecta la ROM ni el parche.

## Cuándo se llaman los scripts del mapa

Para el perfil original de Rojo Fuego USA Rev. 1, la ficha de un mapa
importado con una tabla de scripts ofrece **Cuándo se llaman los scripts**.
La vista de solo lectura separa entradas directas de las tablas de
condiciones por cuadro y al llegar por un acceso. Muestra la dirección
del registro, los dos operandos crudos de cada condición y la dirección
del script de destino. No decide cuándo se cumple una condición ni
interpreta instrucciones, texto o código de esos scripts.

La lectura exige terminadores, rechaza etiquetas desconocidas o repetidas,
limita cada tabla a 64 condiciones y descarta punteros fuera del archivo y
cruces con datos de mapa ya identificados. Esto no certifica propiedad
exclusiva sobre todos los datos de una ROM ni habilita cambios. El formato
de las tablas se contrastó con [el lector de pret/pokefirered](https://github.com/pret/pokefirered/blob/master/src/script.c)
y [sus constantes](https://github.com/pret/pokefirered/blob/master/include/constants/map_scripts.h);
el arnés usa mapas sintéticos.

**Mapas que comparten la tabla** enumera otros mapas cuyo encabezado
validado apunta a la misma dirección de directorio. Al elegir uno, se
vuelve a validar la ROM y se abre su ficha de scripts en modo de solo
lectura. Compartir dirección no implica rutas de juego compartidas ni
permite editar esos datos.

El inspector también cruza las cabeceras de mapa y las disposiciones con
los descriptores y las tablas de eventos validadas. Informa los bytes
compartidos incluso si el descriptor no contiene ninguna fila. Solo muestra
números de fila cuando el solapamiento corresponde a registros reales. No
interpreta scripts ni permite editar la ROM.
