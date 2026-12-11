# Rojo Fuego: mapa auditado del editor de nombres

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

The host-only decoder validates relocatable map headers, metatiles and event
positions; its tiles are 16 pixels wide. It is not a graphic renderer and does
not certify any retail root address. Its public cartridge gate refuses a map
without a verified root, even on known Rev 1. Keep it read-only until Studio's
common canvas and an exact profile are connected.
