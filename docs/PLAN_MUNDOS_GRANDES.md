# Plan: mundos amplios y cámara GBA

Objetivo: permitir mundos de hasta 240×160 tiles (1.920×1.280 píxeles), editarlos por vistas de pantalla y exportarlos con cámara que sigue al primer Héroe. La vista inicial queda en 30×20 para conservar el comportamiento de proyectos anteriores. La capacidad es neutral respecto al género: las escenas sirven como niveles, mapas de aventura, tableros o escenarios de acción.

## Fases

1. **Modelo y migración — Completado.** Dimensiones por escena, redimensionado que conserva la esquina superior izquierda, guardado v16 y compatibilidad con mapas 30×20 anteriores.
2. **Editor por vistas — Completado.** Selector con presets de 30×20, 60×40, 120×80 y 240×160, además de dimensiones personalizadas; navegación horizontal/vertical; pintura, colocación y movimiento usan coordenadas del mundo.
3. **ROM visual — Completado y ejecutado en mGBA.** La escena ROM guarda dimensiones; colisiones y límites trabajan en coordenadas de mundo y la cámara sigue al Héroe dentro de los márgenes. En 0.43.0, los datos de tiles de cada mapa se almacenan consecutivamente al final de los registros de escenas, con un desplazamiento por escena.
4. **SDK C — Completado y ejecutado en mGBA.** Exporta dimensiones por escena, dibuja una escena con desplazamiento de cámara y añade `gba_camera_follow()` para mapas C propios.
5. **Ampliación a 120×80 — Implementada y verificada.** El stride exportado fue de 120×80 por escena y el layout C confirmó el tamaño. `ProjectHarness` guardó la última celda; `MgbaLargeMapHarness` recorrió ambos ejes hasta los límites; `MgbaCSourceHarness` compiló el SDK C con seguimiento al extremo del mundo.
6. **Ampliación a 240×160 — Publicada en 0.42.0.** El runtime recorre el mundo de 1.920×1.280 píxeles, llega al último tile y valida colisiones, cámara y renderer C en el extremo. El editor permite dimensiones personalizadas; los proyectos antiguos conservan las suyas.
7. **Mapas compactos por escena — Verificados en mGBA en 0.43.0.** Los mapas se empaquetan uno tras otro y cada uno ocupa exactamente `mapWidth × mapHeight` bytes; los registros fijos de escenas se mantienen indexables y cada encabezado contiene el desplazamiento relativo del mapa. La ROM valida offsets consecutivos, celdas de borde, animaciones direccionales, movimiento, colisiones y diez juegos de prueba.

## Límites y pendientes relacionados

- El límite actual es 240×160 tiles. Los mapas ocupan su tamaño real y los datos de escena se reservan solo para las escenas del proyecto, no las 64 posibles. El exportador crece la ROM según sus escenas, mapas y animaciones hasta el límite GBA de 32 MiB.
- La ampliación más allá de 240×160 queda como pendiente de producto. La validación en consola física no está planeada; mGBA es el objetivo de verificación vigente.
- La cámara automática aplica al modo visual y sigue al primer Héroe. El juego C puede usar `gba_camera_follow()` y `gba_draw_project_scene_camera()` o programar su cámara.
- No hay un plan activo de validación con cartucho flash. El protocolo histórico [`GBA_HARDWARE_VALIDATION.md`](GBA_HARDWARE_VALIDATION.md) queda fuera de los pendientes actuales.
- Los combates por tabla se compilan desde eventos y tienen verificación propia en `MgbaTableBattleHarness`; sus reglas configurables pendientes están listadas en [`ROADMAP.md`](ROADMAP.md).
