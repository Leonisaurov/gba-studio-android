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

`tests/check-core.sh` genera la ROM sintética temporalmente con una tabla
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

Studio's common canvas can display the literal geometry of the bedroom on
2F in Pallet Town for the exact English FireRed Rev 1 fingerprint above.
This is a 12×9 layout with 16px metatiles, one warp and three background
events. Only the explicit collision edit below is enabled.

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

### Experimental collision edit (one cell per patch)

The typed export proves one action for the exact profiled bedroom: set the
collision field from clear to blocked at either (8, 7) or (9, 6), using
the original coordinate and raw cell value. No graphic, elevation, or event is edited.
In **Editar una ROM → Vista previa del mapa**, tap either supported cell, then
**Bloquear paso**. The colored overlay is a draft; **Deshacer** clears it.
**Exportar BPS** reauthenticates the staged original, confirms the cell and
writes only the BPS through Android's document picker. Undo the first
change before staging the other; a patch cannot contain both edits. This is not a general
map editor: other cells, ROM variants, graphics, scripts and events are not
editable. Exporting this collision does not combine it with a species rename.

The synthetic map harness checks both relocated layouts and refuses stale
cells, event locations, invalid geometry, and occupied collision fields.
Run `harnesses/run-fangame-harness.sh /path/to/authorized-rev1.gba` locally
for the optional exact-cart check. It verifies that replay changes one bit,
refuses an output alias, and removes all temporary files. Do not supply a
commercial cartridge to hosted CI.

The Android API 35 interaction lab exercised the shared canvas, undo and the
system file picker with generated data only (GitHub Actions 48755023587).
That lab verified a BPS read back from the picker; it did not claim retail
Android gameplay. The release build does not include its fixture activity.

### Structural candidate filter (lab only)

Given a profile-owned entry coordinate, the filter takes only defined,
collision-clear cells at the entry elevation. It excludes the border and
the entry, events and their cardinal approaches. It removes one candidate
in a search starting at the entry and rejects the edit if any other cell
reachable in the original graph disappears. Candidate discovery does not
authorize an export and cannot be applied independently to multiple edits;
a second edit must be checked against the already changed draft.

This is not game movement emulation. Equal-height adjacency omits terrain
behavior, coordinates used by scripts, and forced or directional movement.
A new candidate needs a movement check against the actual game engine
before enabling it in Studio. Studio admits only the named cells above;
the filter cannot admit another by itself. The structural harness uses
only generated maps.
