# Plan: mapas grandes y cámara GBA

Objetivo: permitir mundos de hasta 60×40 tiles (480×320 píxeles), editarlos por vistas de pantalla y exportarlos con cámara que sigue al primer Héroe. La vista inicial queda en 30×20 para conservar el comportamiento de proyectos anteriores.

## Fases

1. **Modelo y migración — Completado.** Dimensiones por escena, redimensionado que conserva la esquina superior izquierda, guardado v16 y compatibilidad con mapas 30×20 anteriores.
2. **Editor por vistas — Completado.** Selector de 30×20, 40×30 y 60×40; navegación horizontal/vertical; pintura, colocación y movimiento usan coordenadas del mundo.
3. **ROM visual — Completado y ejecutado en mGBA.** La escena ROM guarda dimensiones, los mapas usan una retícula máxima común, colisiones y límites trabajan en coordenadas de mundo y la cámara sigue al Héroe dentro de los márgenes.
4. **SDK C — Completado y ejecutado en mGBA.** Exporta dimensiones por escena, dibuja una escena con desplazamiento de cámara y añade `gba_camera_follow()` para mapas C propios.
5. **Verificación local — Completada.** `ProjectHarness` comprueba la migración y los bordes del codec; `MgbaLargeMapHarness` recorre horizontal y verticalmente el mapa 60×40; `MgbaCSourceHarness` compila el renderer/cámara C. Los arneses mGBA pasan. La build Android y publicación quedan como verificación final del release.

## Límites y pendientes relacionados

- El límite de mapa es 60×40 tiles; ampliarlo requeriría recalcular el espacio ROM y RAM y validar el impacto en hardware real.
- La cámara automática aplica al modo visual y sigue al primer Héroe. El juego C puede usar `gba_camera_follow()` y `gba_draw_project_scene_camera()` o programar su cámara.
- El plan de consola real sigue en [`GBA_HARDWARE_VALIDATION.md`](GBA_HARDWARE_VALIDATION.md).
- Los combates por tabla se compilan desde eventos y tienen verificación propia en `MgbaTableBattleHarness`; sus reglas configurables pendientes están listadas en [`ROADMAP.md`](ROADMAP.md).
