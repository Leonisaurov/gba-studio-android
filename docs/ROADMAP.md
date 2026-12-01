# Plan de implementación del motor GBA

Este plan convierte las funciones del editor en sistemas que se guardan en el proyecto, se compilan en la ROM y se verifican ejecutando esa ROM en mGBA. Una función no se marca como lista solo porque aparezca en la interfaz.

## Etapa 1 — Mapa y colisiones de tiles

**Completada.** Atlas de 64 tiles editables de 8×8, mapa por escena de 30×20 celdas, pintura y borrado, transparencia y colisión sólida por tile. El formato v4 guarda mapas y atlas. `ProjectHarness`, `RomHarness` y mGBA confirman persistencia, dibujo y bloqueo de una celda sólida.

## Etapa 2 — Eventos ejecutables

**Primera capa implementada y ejecutada en mGBA.** Compila inicio, botón e interacción para diálogos, banderas/variables, mover objetos, cambiar de escena y el bloque explícito `SAVE_GAME`; A cierra cuadros de diálogo después de soltar y volver a pulsar. Al guardar, SRAM conserva escena, posición del primer héroe y hasta 32 valores. `RomHarness` revisa el formato y mGBA ejecuta diálogo, interacción, movimiento, transición y recarga de estado. La app avisa de las acciones no compiladas. Faltan condiciones y más pruebas específicas para banderas.

## Etapa 3 — Movimiento y animación

**Primera capa implementada y ejecutada en mGBA.** Cada Héroe puede conservar controles cenitales o activar física de plataformas con gravedad, salto A, aceleración/frenado y plataformas unidireccionales; cada objeto admite dos fotogramas de caminata. El arnés mGBA comprueba caída, aterrizaje, salto, movimiento horizontal y alternancia de cuadros. Faltan físicas configurables por tipo de material, clips por dirección/estado y más pruebas de límites y esquinas.

## Etapa 4 — Audio y partidas guardadas

**Primera capa de audio y guardado implementada y ejecutada en mGBA.** Un evento reproduce tonos en el canal 1, secuencias de hasta 21 notas al entrar en una escena y muestras editables de 32 pasos con el canal de onda 3; el arnés recoge PCM de las tres rutas. Guardar partida escribe firma, checksum FNV-1a, escena, posición del héroe y hasta 32 banderas/variables en SRAM de 32 KiB. Al reiniciar, el runtime valida y recupera el estado; el arnés también corrompe un byte y confirma que vuelve a la escena inicial. Siguen pendientes bucles y pistas simultáneas, autosave, inventario persistente y pruebas en un cartucho/emulador Android.

## Etapa 5 — Release y compatibilidad

En curso. Generar ROMs con encabezado válido, ejecutar los arneses Java y mGBA y publicar el APK con el mismo paquete y firma persistente. Mantener en la app una lista explícita de lo que aún no se compila.
