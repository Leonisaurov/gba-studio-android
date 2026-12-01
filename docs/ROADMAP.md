# Plan de implementación del motor GBA

Este plan convierte las funciones del editor en sistemas que se guardan en el proyecto, se compilan en la ROM y se verifican ejecutando esa ROM en mGBA. Una función no se marca como lista solo porque aparezca en la interfaz.

## Etapa 1 — Mapa y colisiones de tiles

**Completada.** Atlas de 64 tiles editables de 8×8, mapa por escena de 30×20 celdas, pintura y borrado, transparencia, colisión y fricción por tile. El formato v7 migra proyectos anteriores. `ProjectHarness`, `RomHarness` y mGBA confirman persistencia, dibujo y bloqueo de tiles sólidos.

## Etapa 2 — Eventos ejecutables

**Implementada y ejecutada en mGBA.** El runtime compila eventos de inicio, botón e interacción para diálogos, banderas y variables, condiciones por bandera/objeto y comparaciones numéricas (`=`, `≠`, `>`, `<`, `≥`, `≤`), menús navegables de 2–3 opciones que guardan su resultado como variable y continúan los bloques restantes del mismo disparador, movimiento de objetos, transiciones, combate básico, inventario y equipo, guardado explícito o automático, y lectura de valores numéricos de tablas. Las comparaciones se almacenan en el proyecto v9 y se evalúan en la ROM; arneses Java y mGBA comprueban que la selección se ramifica, se cancela y se guarda en SRAM. Un diálogo requiere soltar y volver a pulsar para cerrarse. SRAM conserva escena, posición del primer héroe y hasta 32 valores. `ProjectHarness`, `RuntimeHarness`, `RomHarness` y `MgbaSystemsHarness` prueban serialización, menús, comparaciones, continuación del flujo, estado, tablas, combate y autosave. El combate ofrece PS, daño fijo y victoria/derrota; no es todavía un sistema Pokémon con movimientos, tipos y varios combatientes.

## Etapa 3 — Movimiento y animación

**Primera capa implementada y ejecutada en mGBA.** Cada Héroe puede conservar controles cenitales o activar física de plataformas con gravedad, salto A, aceleración y plataformas unidireccionales; cada objeto admite dos fotogramas de caminata y el Héroe puede usar sprites base distintos al mirar arriba, izquierda o derecha. Los tiles configuran fricción de 0 (hielo) a 4 (agarre alto). El arnés mGBA comprueba salto, aterrizaje, sprite direccional, aceleración, fricción y cuadros de caminata. Siguen pendientes ciclos de animación separados por dirección/estado, más tipos de material (por ejemplo, rebote) y pruebas automatizadas de esquinas y límites.

## Etapa 4 — Audio y partidas guardadas

**Implementada y ejecutada en mGBA.** Dos pistas musicales independientes pueden tocar simultáneamente en los canales cuadrados 1 y 2; cada una admite hasta 21 notas y repetición. También se compilan tonos y muestras editables de 32 pasos en el canal de onda 3, y `MgbaAudioHarness` comprueba PCM. El guardado almacena firma, checksum FNV-1a, escena, posición del héroe y hasta 32 valores en SRAM de 32 KiB. El runtime valida y recupera el estado; los arneses prueban restauración y rechazo de checksum dañado. El equipo e inventario persisten como contadores, pero todavía no tienen acciones de usar/equipar ni base de datos de objetos en la ROM.

## Etapa 5 — Release y compatibilidad

**Verificada para la versión en curso.** Se ejecutan los arneses Java y cinco ROMs de prueba en mGBA, y Android compila con el paquete y la firma persistente de las versiones anteriores. La vista «Probar» abre en memoria los mismos bytes de ROM del exportador. Cada release conserva advertencias de las funciones que no entran en la ROM.

## Etapa 6 — Entorno programable general

**Primera capa de lógica programable implementada y ampliada.** El evento «Ejecutar script» abre un editor multilinea y compila bytecode común a `GameRuntime` y al runtime ARM7TDMI. Incluye variables enteras, banderas, inventario, movimiento y posición de objetos, `spawn` y `remove` sobre plantillas de escena, saltos, comparaciones, etiquetas y cambios de escena; las entidades creadas conservan sprites y propiedades de colisión/interacción. Un bloque tiene hasta 32 instrucciones y una activación hasta 64 pasos. `ProjectHarness`, `RuntimeHarness`, `RomHarness` y `MgbaSystemsHarness` cubren compilación, cambios de estado, copia y eliminación de entidades, interacción dinámica en ROM, condición numérica y continuación del flujo. El formato de escena crece a 272 bytes por evento y las ROMs a 4 MiB. La capa permite lógicas variadas, aunque todavía no reemplaza una toolchain de C ni amplía todos los subsistemas del motor.
