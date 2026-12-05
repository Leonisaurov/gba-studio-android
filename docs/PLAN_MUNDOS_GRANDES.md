# Plan: mundos amplios y cámara GBA

Objetivo: permitir mundos de hasta 120×80 tiles (960×640 píxeles), editarlos por vistas de pantalla y exportarlos con cámara que sigue al primer Héroe. La vista inicial queda en 30×20 para conservar el comportamiento de proyectos anteriores. La capacidad es neutral respecto al género: las escenas sirven como niveles, mapas de aventura, tableros o escenarios de acción.

## Fases

1. **Modelo y migración — Completado.** Dimensiones por escena, redimensionado que conserva la esquina superior izquierda, guardado v16 y compatibilidad con mapas 30×20 anteriores.
2. **Editor por vistas — Completado.** Selector de 30×20, 40×30, 60×40, 80×60 y 120×80; navegación horizontal/vertical; pintura, colocación y movimiento usan coordenadas del mundo.
3. **ROM visual — Completado y ejecutado en mGBA.** La escena ROM guarda dimensiones, los mapas usan una retícula máxima común, colisiones y límites trabajan en coordenadas de mundo y la cámara sigue al Héroe dentro de los márgenes.
4. **SDK C — Completado y ejecutado en mGBA.** Exporta dimensiones por escena, dibuja una escena con desplazamiento de cámara y añade `gba_camera_follow()` para mapas C propios.
5. **Ampliación a 120×80 — Implementada y verificada.** El stride exportado es 120×80 por escena y el layout C confirma el tamaño. `ProjectHarness` guarda la última celda; `MgbaLargeMapHarness` recorre ambos ejes hasta los límites de 960×640 píxeles, comprueba cámara y borde; `MgbaCSourceHarness` compila y ejecuta el SDK C con seguimiento al extremo del mundo.

## Límites y pendientes relacionados

- El límite actual es 120×80 tiles. El exportador ahora reserva datos para las escenas que usa el proyecto, no las 64 posibles; una escena con mapa máximo sigue cabiendo en la ROM base de 4 MiB. Un proyecto con muchas escenas puede crecer hasta 8 MiB, dentro del rango de GBA de 32 MiB. Cada escena todavía reserva el stride máximo de 9.600 celdas; comprimir mapas por escena requerirá migrar el layout de ROM.
- La ampliación más allá de 120×80 queda como pendiente de producto. La validación en consola física no está planeada; mGBA es el objetivo de verificación vigente.
- La cámara automática aplica al modo visual y sigue al primer Héroe. El juego C puede usar `gba_camera_follow()` y `gba_draw_project_scene_camera()` o programar su cámara.
- No hay un plan activo de validación con cartucho flash. El protocolo histórico [`GBA_HARDWARE_VALIDATION.md`](GBA_HARDWARE_VALIDATION.md) queda fuera de los pendientes actuales.
- Los combates por tabla se compilan desde eventos y tienen verificación propia en `MgbaTableBattleHarness`; sus reglas configurables pendientes están listadas en [`ROADMAP.md`](ROADMAP.md).
