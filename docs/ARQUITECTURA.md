# Arquitectura

## Módulos

`core` es Java estándar y no importa clases de Android. `GameProject` contiene escenas; cada escena contiene objetos y reglas. `ProjectCodec` guarda y abre el formato JSON versionado `.gba-project`. `ProjectValidator` revisa límites básicos antes de exportar.

`GameRuntime` ejecuta una selección pequeña de eventos para la vista previa: al iniciar, al tocar un objeto o al pulsar A/B; sus acciones incluyen diálogo, bandera, movimiento y cambio de escena. La vista previa sirve para revisar el modelo del proyecto, no sustituye un runtime completo de GBA.

`app` presenta el flujo de creación en pantallas nativas. La edición se guarda automáticamente en preferencias privadas; al exportar o importar, el usuario elige un archivo con el selector del sistema Android.

## Exportador actual

`GbaRomExporter` escribe un encabezado pequeño, código ARM7TDMI para activar el modo de vídeo 3 y rutinas de relleno por rectángulo. El resultado representa una escena fija y no interpreta eventos, controles, animaciones ni sonido. Todavía no se ha ejecutado en hardware o emulador.

## Siguientes etapas

1. Editor de tiles de 8 × 8 y paletas BGR555.
2. Animaciones y estados de personaje.
3. Colisiones y reglas visuales con condiciones.
4. Runtime de juego compilado para ROM con sonido y guardado.
5. Validación del ROM en mGBA y, después, en hardware autorizado.
