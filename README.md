# GBA Studio

Editor Android en español para crear juegos originales de Game Boy Advance. Un proyecto vacío abre una escena vacía; las plantillas son opcionales. Los proyectos se guardan como `.gba-project` y se pueden volver a abrir en la app.

## Exportar y probar

**Probar** compila el proyecto en ese momento y entrega los mismos bytes `.gba` al núcleo nativo mGBA que incluye la app. mGBA ejecuta el programa ARM7TDMI real de la ROM, recibe los botones GBA y devuelve imagen y audio emulados. No se usa una escena simulada aparte para la prueba.

El exportador genera un encabezado GBA con logo, checksum y vector de entrada, enlaza el runtime ARM7TDMI y empaqueta hasta 64 escenas. El runtime mueve al primer Héroe con la cruceta, dibuja el mapa de tiles de cada escena y detiene al jugador ante tiles sólidos o plataformas. Ejecuta diálogos de inicio e interacción, acciones de botón, movimientos sencillos y cambios de escena; un Portal con **Interactuar → Cambiar de escena** abre la siguiente escena al pulsar A.

La ROM compila sprites de objeto y tiles de 8×8 píxeles con transparencia y una paleta retro compartida de 16 colores. Cada escena tiene un mapa de 30×20 celdas; los tiles pueden bloquear el paso. El Héroe conserva el control cenital o puede activar el modo plataformas, que añade gravedad, salto con A, aceleración, frenado y plataformas de un solo sentido. Se pueden dibujar hasta dos fotogramas que se alternan al caminar. Los eventos pueden emitir tonos cuadrados, reproducir una secuencia de hasta 21 notas al entrar a una escena y disparar muestras dibujadas de 32 pasos en el canal de onda GBA. El bloque **Guardar partida** escribe en SRAM la escena, posición del Héroe y hasta 32 banderas o variables; al volver a abrir la ROM, restaura esos valores y rechaza datos dañados mediante checksum. Aún faltan bucles musicales, varias pistas simultáneas, guardado automático, ramas condicionales, combate e inventario. Las tablas de datos permanecen en el proyecto editable. Antes de exportar, la app enumera las funciones que esa ROM no incluirá.

Para editar arte, selecciona un objeto en la escena y abre **Dibujar sprite 8×8**. Toca o arrastra sobre la cuadrícula y elige uno de los 15 colores o transparencia. Los objetos empiezan con un sprite pixelado editable, y el archivo de proyecto conserva los píxeles.

La pestaña **Tiles** permite crear tiles, editar su dibujo y decidir si bloquean el movimiento. Elige un tile y pinta o arrastra en el mapa; el botón de borrador limpia celdas. El atlas y los mapas de cada escena se guardan en el proyecto y se compilan en la ROM.

En **Objetos**, edita el Héroe y activa **Modo plataformas** para configurar velocidad máxima, gravedad, fuerza de salto y aceleración/frenado. Desde **Fotogramas de caminata** añade y dibuja hasta dos variantes de sprite; la ROM las alterna mientras el jugador se desplaza horizontalmente.

El runtime usa las reglas de pantalla de GBA de 240 × 160 y ejecuta la escena inicial del proyecto. mGBA usa arranque HLE sin incluir una BIOS comercial. No se incluyen ROMs de juegos existentes.

Para persistir una partida en la ROM, crea un bloque de evento **Al pulsar START → guardar partida** después de definir el estado que quieres conservar. También puedes ejecutar ese bloque desde otros disparadores disponibles.

## Probar la compilación

Con Android SDK, NDK 27.2.12479018, CMake 3.22.1 y Java 21:

```sh
./tools/build-gba-engine.sh
./harnesses/run-harnesses.sh
./harnesses/run-mgba-rom-harness.sh
./gradlew assembleDebug
```

`run-mgba-rom-harness.sh` exporta cuatro ROMs y las ejecuta con el mismo núcleo mGBA: comprueba escenas, eventos, diálogos, colisión sólida, gravedad, aterrizaje, salto, aceleración, animación, SRAM, secuencia musical, tono y muestra PCM, incluyendo reinicio y checksum dañado. No necesita Android Studio ni un dispositivo Android. La compilación de la app incluye mGBA para ARM64, ARM de 32 bits y x86_64.

APK de depuración: `app/build/outputs/apk/debug/app-debug.apk`.

## Versiones Android

La app consulta al abrir los tags y releases públicos de GitHub. Si encuentra una versión más nueva, muestra un aviso con un enlace a sus notas y archivos. Al subir un tag `vMAJOR.MINOR.PATCH`, el workflow compila y publica el APK de esa versión.

Las APK de release se firman intencionalmente con la clave Android debug de `signing/gba-studio-debug.keystore` (alias y contraseñas estándar `androiddebugkey`/`android`). La clave privada está versionada deliberadamente para que GitHub Actions firme todas las releases con la misma identidad, sin secretos de firma; cualquier persona con acceso al repositorio puede usarla para firmar otra APK con esa identidad. Es una clave para desarrollo y pruebas, no se debe usar para Google Play ni se considera una identidad de producción. Las releases antiguas `v0.2.0` y `v0.3.0` tienen certificados debug distintos; las siguientes releases mantienen la firma de `v0.4.0`.

## Estructura

- `app/`: interfaz Android, controles táctiles y JNI hacia mGBA.
- `app/src/main/cpp/mgba/`: submódulo oficial mGBA 0.10.5, fijado al commit `26b7884` (MPL-2.0).
- `core/`: modelo del proyecto, formato JSON, validador y exportador de ROM.
- `core/src/main/gba/`: runtime freestanding compilado para ARM7TDMI.
- `harnesses/`: arneses Java y ejecución host del núcleo mGBA.
- `tools/build-gba-engine.sh`: genera el binario del runtime usando NDK LLVM.

El archivo de licencia de mGBA se incluye en `app/src/main/assets/licenses/`; sus fuentes se distribuyen en el submódulo del repositorio. La fuente Press Start 2P incluye su licencia SIL OFL.

## Referencia

Se usó GBA2APK como referencia de alto nivel para la relación entre una app Android, un núcleo nativo y una imagen de juego. Su código, ROM, recursos y assets no se incorporaron. El runtime general de GBA Studio está hecho para proyectos originales y no parte de una ROM Pokémon.
