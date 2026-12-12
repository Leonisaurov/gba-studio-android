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

The optional static preview uses the same canvas and keeps event markers
and cell inspection. The catalog can also draw other small backgrounds when
both versioned tileset descriptors identify callback-free, compressed
banks with a bounded metatile layout. Tile streams occupy only the consumed
and aligned LZ77 bytes. Out-of-range tiles, palette or layer IDs, pointers
that alias another owned range, animated/raw tilesets and bigger maps stay
in the structural viewer. The same exact cartridge fingerprint gates both
views.

This preview depicts only the background assets, not sprites, palette
effects, camera movement or a live game frame. An independent local mGBA
comparison reached the player's ground floor through the stock staircase
and matched all 840 descriptors and 17,920 pixels of its 70 fully visible
cells. Other maps admitted by the structural rules were not compared in
game. The test did not store or upload game images.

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
