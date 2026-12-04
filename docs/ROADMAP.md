# Plan de implementación del motor GBA

Este plan convierte las funciones del editor en sistemas que se guardan en el proyecto, se compilan en la ROM y se verifican ejecutando esa ROM en mGBA. Una función no se marca como lista solo porque aparezca en la interfaz.

## Etapa 1 — Mapa y colisiones de tiles

**Completada.** Atlas de 64 tiles editables de 8×8, mapa por escena de 30×20 celdas, pintura y borrado, transparencia, colisión y fricción por tile. El formato v7 migra proyectos anteriores. `ProjectHarness`, `RomHarness` y mGBA confirman persistencia, dibujo y bloqueo de tiles sólidos.

## Etapa 2 — Eventos ejecutables

**Implementada y ejecutada en mGBA.** El runtime compila eventos de inicio, botón e interacción para diálogos, banderas y variables, condiciones por bandera/objeto y comparaciones numéricas (`=`, `≠`, `>`, `<`, `≥`, `≤`), menús navegables de 2–3 opciones que guardan su resultado como variable y continúan los bloques restantes del mismo disparador, movimiento de objetos, transiciones, combate básico, inventario y equipo, guardado explícito o automático, y lectura de valores numéricos de tablas. Las comparaciones se almacenan en el proyecto v9 y se evalúan en la ROM; arneses Java y mGBA comprueban que la selección se ramifica, se cancela y se guarda en SRAM. Un diálogo requiere soltar y volver a pulsar para cerrarse. SRAM conserva escena, posición del primer héroe y hasta 32 valores. `ProjectHarness`, `RuntimeHarness`, `RomHarness` y `MgbaSystemsHarness` prueban serialización, menús, comparaciones, continuación del flujo, estado, tablas, combate y autosave. El combate ofrece PS, daño fijo y victoria/derrota; no es todavía un sistema Pokémon con movimientos, tipos y varios combatientes.

## Etapa 3 — Movimiento y animación

**Primera capa implementada y ejecutada en mGBA.** Cada Héroe puede conservar controles cenitales o activar física de plataformas con gravedad, salto A, aceleración y plataformas unidireccionales; el editor permite dos fotogramas compartidos y hasta dos poses de caminata propias para cada dirección personalizada. El runtime usa la pose base al estar quieto y alterna el ciclo correspondiente al moverse; el exportador añade los ciclos a la ROM sin cambiar el tamaño de los registros de escena. Los tiles configuran fricción de 0 (hielo) a 4 (agarre alto) y rebote de 0 a 4; un tile sólido rebotador aplica un impulso proporcional a la fuerza de salto del héroe. `MgbaPhysicsHarness` comprueba ciclos izquierda distintos en mGBA, además de salto, aterrizaje, aceleración, fricción, bordes y salto en esquina; `MgbaBoundaryHarness` prueba los cuatro bordes y esquinas cenitales; `MgbaBounceHarness` comprueba rebote; `MgbaCollisionHarness` prueba techo sólido y contacto de borde con/sin solape.

## Etapa 4 — Audio y partidas guardadas

**Implementada y ejecutada en mGBA.** Dos pistas musicales independientes pueden tocar simultáneamente en los canales cuadrados 1 y 2; cada una admite hasta 21 notas y repetición. También se compilan tonos y muestras editables de 32 pasos en el canal de onda 3, y `MgbaAudioHarness` comprueba PCM. El modo visual guarda firma, checksum FNV-1a, escena, posición del héroe y hasta 32 valores en SRAM de 32 KiB; el SDK C añade cuatro slots de 8 KiB con dos bancos, hasta 4.080 bytes por slot y fallback al banco anterior si el checksum falla. `MgbaSaveHarness` y `MgbaCSourceHarness` prueban persistencia en mGBA. El catálogo de objetos reutiliza campos de efecto, variable de destino y ranura; los eventos de usar y equipar consultan ese registro al compilar. Los campos de texto elegidos en tablas se incrustan en los eventos de diálogo de la ROM. `RuntimeHarness` y `MgbaSystemsHarness` comprueban consumo, efectos, cambio de equipo, texto en pantalla y autosave.

## Etapa 5 — Release y compatibilidad

**Verificada para la versión en curso.** Se ejecutan los arneses Java, ocho ROMs visuales y una ROM compilada desde C en mGBA; Android compila con el paquete y la firma persistente de las versiones anteriores. La vista «Probar» abre en memoria los mismos bytes de ROM del exportador. El workflow de release ejecuta ambos harnesses de ROM antes de publicar.

## Etapa 6 — Entorno programable general

**C freestanding, recursos del editor y scripts visuales ampliados.** El evento «Ejecutar script» compila bytecode común a `GameRuntime` y ARM7TDMI: hasta 128 instrucciones por bloque, 1024 bytes y 4096 pasos por activación; `ProjectHarness`, `RuntimeHarness`, `RomHarness` y `MgbaSystemsHarness` verifican límites, ramificaciones y entidades dinámicas. Las tablas editables siguen siendo genéricas; el flujo visual puede compilar un campo numérico a variable o enlazar un campo de texto a un diálogo. El catálogo de objetos aporta efectos y ranuras reutilizables. La pestaña Código integra TinyCC ARM y un SDK GBA; `GbaCProjectAssets` genera `gba_project_assets.h/.c` con tiles, sprites, mapas y colocaciones. `gba_draw_project_scene` reutiliza la escena visual; el código C define su jugabilidad. El editor C añade resaltado, líneas, sangría, autocompletado, navegación de errores, compilación directa y depuración por trazas/pausa/paso de cuadro. El harness mGBA ejecuta compilación multifuente, datos inicializados/BSS, memoria, gráficos, una escena del editor, trazas, lectura de botones y SRAM. La ruta C reserva 192 KiB para globales, 63 KiB para heap y 1 KiB para depuración. No incluye FPU ni sistema operativo/bibliotecas host: son límites del runtime freestanding para ARM7TDMI.

## Pendientes de producto registrados desde 0.27.0

1. **Entorno de código C de pies a cabeza — Completado en 0.28.0.** Incluye resaltado, números de línea, sangría/cierre de pares, autocompletado de SDK/proyecto, diagnóstico navegable, compilación directa, consola de trazas y pausa/paso de cuadro. `gba_draw_project_scene()` reutiliza mapas y colocaciones del editor. Las reglas del juego siguen bajo control C. El runtime sigue siendo freestanding para ARM7TDMI: no ofrece FPU, OS ni bibliotecas host, por incompatibilidad con la plataforma.
2. **Sistemas de juego visuales más completos — Pendiente.** Ampliar el combate más allá de PS/daño fijo/victoria-derrota, con datos reutilizables, varios combatientes y acciones configurables sin acoplar el editor a un solo género.
3. **Mundos más grandes — Pendiente.** Añadir cámara, mapas con dimensiones elegibles y desplazamiento por escenas; quitar la equivalencia actual de un mapa de 30×20 celdas con una pantalla completa.
4. **Validación en hardware GBA — Pendiente.** La verificación actual se hace en mGBA; falta un plan reproducible de pruebas en consola y cartucho flash compatibles.
