# Arquitectura

## Módulos

`core` es Java estándar y no depende de Android. `GameProject` agrupa escenas, objetos y tablas configurables. Cada tabla contiene campos y registros editables; no está limitada a un género. `ProjectCodec` guarda y abre el formato JSON versionado `.gba-project`, y `ProjectValidator` revisa límites básicos antes de exportar.

`GameRuntime` ejecuta eventos sencillos para la vista de prueba: al iniciar, tocar un objeto o pulsar A/B. Las acciones cubren diálogos, banderas, variables, movimiento, cambios de escena, inventario, equipo y solicitudes de combate. `TurnBattleEngine` resuelve turnos con velocidad, atributos, movimientos y efectividad de tipos configurable.

`app` presenta el editor Android nativo. Los proyectos nuevos comienzan vacíos; los kits opcionales de RPG de criaturas, plataformas y puzzle solo preparan escenas, objetos y tablas iniciales que se pueden editar o borrar. El editor permite crear tablas y campos para otras mecánicas. Los cambios se guardan automáticamente en preferencias privadas; al importar o exportar, la persona elige un archivo con el selector del sistema Android.

`UpdateChecker` consulta en un hilo de fondo el API público de GitHub para buscar releases y tags estables en formato semántico. Si detecta una versión mayor que la instalada, muestra un diálogo y abre la página de esa release. El workflow `android-release.yml` compila el APK para cada tag `vMAJOR.MINOR.PATCH` y lo adjunta a la release.

El workflow de release firma intencionalmente con la clave debug versionada en `signing/gba-studio-debug.keystore`, con alias y contraseñas estándar `androiddebugkey`/`android`, para que las releases mantengan una identidad sin secretos de Actions. La clave privada queda publicada en el repositorio: cualquiera con acceso puede firmar otra APK con la misma identidad. Es una clave de desarrollo, no apta para Google Play. Las APK de `v0.2.0` y `v0.3.0` salieron con certificados debug efímeros distintos; Android no permite actualizarlas encima de otra firma, así que la transición a esta clave requiere una reinstalación. Las siguientes versiones conservan la firma.

## Estilo visual

La app arranca sin un proyecto cargado. «Crear juego vacío» entra directamente a una escena sin objetos ni datos; «Ver plantillas de género» abre una galería con tarjetas seleccionables. Para abrir el último trabajo guardado, la persona pulsa «Continuar último proyecto».

En el editor, las cinco pestañas permanecen visibles sin desplazamiento horizontal. La pantalla de escenas no usa un contenedor de scroll: el selector de escena, el lienzo, la paleta de objetos y las herramientas caben juntos. Las secciones con contenido variable (objetos, datos, eventos y ROM) desplazan su panel bajo las pestañas fijas. El lienzo bloquea la intercepción táctil al empezar sobre una pieza y calcula el arrastre desde su posición inicial, evitando que el scroll padre robe el gesto o acumule desplazamiento.

La interfaz usa la fuente pixel art Press Start 2P, una paleta índigo, turquesa y ámbar, marcos rectangulares de borde grueso y un icono con silueta de consola portátil. El lienzo de baja resolución dibuja sprites cuadrados, cuadrícula de tiles de 8 × 8 y líneas de trama. La vista del juego conserva la resolución lógica GBA de 240 × 160.

## Exportador actual

`GbaRomExporter` escribe un encabezado pequeño y código ARM7TDMI para activar el modo de vídeo 3 y dibujar rectángulos. El resultado representa una escena fija; no interpreta eventos, controles, animaciones ni sonido. No se ha ejecutado en hardware o emulador.

## Próximas etapas técnicas

1. Editor de tiles de 8 × 8 y paletas BGR555.
2. Animaciones, estados de personaje y colisiones.
3. Condiciones y acciones configurables con más detalle en el editor visual.
4. Runtime compilado para ROM con controles, sonido y guardado.
5. Validación de ROM en mGBA y, después, en hardware autorizado.
