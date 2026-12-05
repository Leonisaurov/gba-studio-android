# Protocolo histórico de consola GBA

**Estado: no planeado.** Este archivo se conserva como referencia histórica y no forma parte del roadmap ni de la validación requerida del producto. La verificación vigente usa los harnesses de Java y mGBA.

El texto siguiente describe un protocolo opcional por si el alcance cambia en el futuro. No hay ejecución programada ni se requiere una consola o flashcart para completar el trabajo actual.

## Preparación

1. Compila una APK con `./gradlew :app:assembleRelease` y ejecuta `./harnesses/run-harnesses.sh`, `./harnesses/run-mgba-rom-harness.sh` y `./harnesses/run-mgba-c-project-harness.sh`.
2. En la aplicación, crea una ROM visual y otra desde C. Exporta ambas sin modificar el resultado después.
3. Calcula y anota `sha256sum juego-visual.gba juego-c.gba`; guarda las ROM junto con la versión de GBA Studio.
4. Usa una consola GBA funcional, una tarjeta flash compatible con GBA, una microSD que el cartucho reconozca y una batería estable. Sigue el manual del fabricante para formateo y firmware.
5. Arranca cada ROM desde la tarjeta flash. No actualices firmware ni escribas partidas durante una batería baja.

## Casos de prueba

| Caso | Acción | Criterio de aprobación |
| --- | --- | --- |
| Inicio visual | Arranca la ROM visual tres veces en frío | Siempre aparece la escena inicial, sin pantalla vacía ni bloqueo |
| Controles | Prueba A, B, Start, Select, direcciones, L y R | Cada entrada responde a su acción configurada y no queda pulsada al soltar |
| Mapa y colisión | Camina contra suelo y paredes sólidos; cruza tiles libres | El personaje se detiene en sólidos y atraviesa los tiles libres |
| Escenas | Activa una transición entre dos escenas | Cambian el fondo y los objetos según la escena destino |
| Audio | Reproduce música, tono y muestra de onda | Se oye sin distorsión persistente; el juego conserva el ritmo y sigue respondiendo |
| Partida SRAM | Guarda, apaga por 10 segundos y vuelve a iniciar | La partida reaparece; un slot vacío sigue informándose como vacío |
| ROM C | Arranca la ROM C y verifica escena, dibujo y botones programados | El código C controla el juego y la ROM sigue respondiendo a entradas físicas |
| Estabilidad | Juega cada ROM durante 15 minutos y reinicia | No hay cuelgues, corrupción visible ni pérdida de control |

## Registro de ejecución

Completa una fila por combinación de consola y flashcart. Guarda las ROM y este registro con el reporte del fallo.

| Fecha | Consola / revisión | Flashcart / firmware | Versión de app | SHA-256 ROM visual | SHA-256 ROM C | Resultado / notas |
| --- | --- | --- | --- | --- | --- | --- |
| Sin ejecución planeada | — | — | — | — | — | — |

Una prueba fallida debe conservar el caso, los pasos exactos, el resultado observado, una foto o video cuando sea posible, y el hash de la ROM. La prueba se considera completa cuando todos los casos pasan en al menos una consola y flashcart, y otra persona puede repetir el registro.
