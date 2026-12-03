# Plan de implementación del motor GBA

Este plan convierte las funciones del editor en sistemas que se guardan en el proyecto, se compilan en la ROM y se verifican ejecutando esa ROM en mGBA. Una función no se marca como lista solo porque aparezca en la interfaz.

## Etapa 1 — Mapa y colisiones de tiles

**Completada.** Atlas de 64 tiles editables de 8×8, mapa por escena de 30×20 celdas, pintura y borrado, transparencia, colisión y fricción por tile. El formato v7 migra proyectos anteriores. `ProjectHarness`, `RomHarness` y mGBA confirman persistencia, dibujo y bloqueo de tiles sólidos.

## Etapa 2 — Eventos ejecutables

**Implementada y ejecutada en mGBA.** El runtime compila eventos de inicio, botón e interacción para diálogos, banderas y variables, condiciones por bandera/objeto y comparaciones numéricas (`=`, `≠`, `>`, `<`, `≥`, `≤`), menús navegables de 2–3 opciones que guardan su resultado como variable y continúan los bloques restantes del mismo disparador, movimiento de objetos, transiciones, combate básico, inventario y equipo, guardado explícito o automático, y lectura de valores numéricos de tablas. Las comparaciones se almacenan en el proyecto v9 y se evalúan en la ROM; arneses Java y mGBA comprueban que la selección se ramifica, se cancela y se guarda en SRAM. Un diálogo requiere soltar y volver a pulsar para cerrarse. SRAM conserva escena, posición del primer héroe y hasta 32 valores. `ProjectHarness`, `RuntimeHarness`, `RomHarness` y `MgbaSystemsHarness` prueban serialización, menús, comparaciones, continuación del flujo, estado, tablas, combate y autosave. El combate ofrece PS, daño fijo y victoria/derrota; no es todavía un sistema Pokémon con movimientos, tipos y varios combatientes.

## Etapa 3 — Movimiento y animación

**Primera capa implementada y ejecutada en mGBA.** Cada Héroe puede conservar controles cenitales o activar física de plataformas con gravedad, salto A, aceleración y plataformas unidireccionales; cada objeto admite dos fotogramas de caminata y el Héroe puede usar sprites base distintos al mirar arriba, izquierda o derecha. Los tiles configuran fricción de 0 (hielo) a 4 (agarre alto) y rebote de 0 a 4; un tile sólido rebotador aplica un impulso proporcional a la fuerza de salto del héroe. `MgbaPhysicsHarness` prueba salto, aterrizaje, sprite direccional, aceleración, fricción, cuadros de caminata, bordes laterales y salto desde la esquina inferior izquierda; `MgbaBoundaryHarness` prueba los cuatro bordes y esquinas en control cenital; `MgbaBounceHarness` comprueba el rebote en la ROM. Siguen pendientes ciclos de animación separados por dirección/estado y las pruebas de techo/plataformas y esquinas entre objetos.

## Etapa 4 — Audio y partidas guardadas

**Implementada y ejecutada en mGBA.** Dos pistas musicales independientes pueden tocar simultáneamente en los canales cuadrados 1 y 2; cada una admite hasta 21 notas y repetición. También se compilan tonos y muestras editables de 32 pasos en el canal de onda 3, y `MgbaAudioHarness` comprueba PCM. El modo visual guarda firma, checksum FNV-1a, escena, posición del héroe y hasta 32 valores en SRAM de 32 KiB; el SDK C añade cuatro slots de 8 KiB con dos bancos, hasta 4.080 bytes por slot y fallback al banco anterior si el checksum falla. `MgbaSaveHarness` y `MgbaCSourceHarness` prueban persistencia en mGBA. «Usar objeto» consume una unidad y aplica un efecto numérico; «Equipar objeto» ocupa una ranura nombrada y devuelve el anterior al inventario. `RuntimeHarness` y `MgbaSystemsHarness` comprueban el consumo, cambio de equipo, pantalla y autosave. Sigue pendiente una base de datos de objetos con estadísticas y efectos reutilizables dentro de la ROM.

## Etapa 5 — Release y compatibilidad

**Verificada para la versión en curso.** Se ejecutan los arneses Java, siete ROMs visuales y una ROM compilada desde C en mGBA; Android compila con el paquete y la firma persistente de las versiones anteriores. La vista «Probar» abre en memoria los mismos bytes de ROM del exportador. El workflow de release ejecuta ambos harnesses de ROM antes de publicar.

## Etapa 6 — Entorno programable general

**C freestanding, recursos del editor y scripts visuales ampliados.** El evento «Ejecutar script» compila bytecode común a `GameRuntime` y ARM7TDMI: hasta 128 instrucciones por bloque, 1024 bytes y 4096 pasos por activación; `ProjectHarness`, `RuntimeHarness`, `RomHarness` y `MgbaSystemsHarness` verifican límites, ramificaciones y entidades dinámicas. La pestaña Código integra TinyCC ARM, runtime y un SDK GBA; `GbaCProjectAssets` genera `gba_project_assets.h/.c` con tiles y sprites base, direccionales y de caminata, y los helpers C de dibujo se ejecutan en `MgbaCSourceHarness`. El harness compila una ROM de varios archivos C y ejecuta en mGBA el arranque, datos inicializados y BSS, asignación de memoria, gráficos propios y generados, texto, blit y lectura de botones. La ruta C reserva 192 KiB para datos globales y 64 KiB de heap. Sus límites explícitos siguen siendo coma flotante y sistema operativo/bibliotecas host; el programa C arma sus escenas, mapas y eventos y es dueño de la ROM completa.
