# Arneses Java

Ejecuta `./harnesses/run-harnesses.sh` desde cualquier carpeta si el JDK 17 o posterior está en el `PATH`.

- `ProjectHarness`: codifica y recupera un proyecto con texto Unicode.
- `RuntimeHarness`: dispara eventos, cambia de escena, mueve un personaje y comprueba errores de posición.
- `RomHarness`: comprueba tamaño, vector de entrada, identificador y suma del encabezado; altera un byte para confirmar que la validación falla.
- `PixelGridHarness`: comprueba el umbral táctil, el arrastre desde la posición inicial y el ajuste a los límites de la escena.

Estos arneses comprueban datos y lógica Java. No ejecutan ni certifican el código ARM de la ROM generada.
