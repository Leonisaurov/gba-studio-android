# Plan de implementación del motor GBA

Este plan convierte las funciones del editor en sistemas que se guardan en el proyecto, se compilan en la ROM y se verifican ejecutando esa ROM en mGBA. Una función no se marca como lista solo porque aparezca en la interfaz.

## Etapa 1 — Mapa y colisiones de tiles

**Completada.** Atlas de 64 tiles editables de 8×8, mapa por escena de 30×20 celdas, pintura y borrado, transparencia y colisión sólida por tile. El formato v4 guarda mapas y atlas. `ProjectHarness`, `RomHarness` y mGBA confirman persistencia, dibujo y bloqueo de una celda sólida.

## Etapa 2 — Eventos ejecutables

**Primera capa implementada y ejecutada en mGBA.** Compila inicio, botón e interacción para diálogos, banderas/variables volátiles, mover objetos y cambiar de escena; A cierra cuadros de diálogo después de soltar y volver a pulsar. `RomHarness` revisa el formato y mGBA ejecuta diálogo de inicio, interacción, movimiento por botón y transición. La app avisa de las acciones no compiladas. Falta añadir condiciones, lectura/escritura persistente de variables, más acciones y pruebas específicas para banderas.

## Etapa 3 — Movimiento y animación

**Primera capa implementada y ejecutada en mGBA.** Cada Héroe puede conservar controles cenitales o activar física de plataformas con gravedad, salto A, aceleración/frenado y plataformas unidireccionales; cada objeto admite dos fotogramas de caminata. El arnés mGBA comprueba caída, aterrizaje, salto, movimiento horizontal y alternancia de cuadros. Faltan físicas configurables por tipo de material, clips por dirección/estado y más pruebas de límites y esquinas.

## Etapa 4 — Audio y partidas guardadas

Pendiente. Añadir efectos y música desde recursos editables y guardar variables, banderas, inventario y escena en SRAM. Verificar reproducción y lectura/escritura de SRAM con el núcleo mGBA de escritorio; no incluir archivos BIOS ni música con licencia ajena.

## Etapa 5 — Release y compatibilidad

En curso. Generar ROMs con encabezado válido, ejecutar los arneses Java y mGBA y publicar el APK con el mismo paquete y firma persistente. Mantener en la app una lista explícita de lo que aún no se compila.
