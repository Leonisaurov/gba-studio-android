# GBA Studio

Editor Android en español para crear juegos originales de Game Boy Advance desde cero. La app inicia con el espacio de trabajo vacío y sin proyecto abierto. Crear o retomar un proyecto es una decisión explícita. Al crear uno, puedes elegir entre comenzar sin contenido o preparar una plantilla de RPG de criaturas, plataformas o puzzle; todas se pueden modificar libremente.

La interfaz usa una fuente pixel art Press Start 2P, una paleta índigo, turquesa y ámbar, paneles rectangulares con bordes de píxel, una insignia de consola de 8 bits y un lienzo de 240 × 160 píxeles con dibujo pixelado y trama tipo CRT.

## Qué puedes crear

- Escenas y pantallas propias, con objetos que puedes colocar, mover, cambiar de color y renombrar.
- Tablas editables con campos y registros personalizados para criaturas, ataques, niveles, cartas, misiones, inventario o cualquier sistema de datos.
- Eventos visuales para diálogos, banderas, variables, movimiento, cambios de escena, inventario y equipo.
- Proyectos de RPG de criaturas con tipos, movimientos, atributos y un simulador de combate por turnos. La tabla de efectividad de tipos se puede editar.
- Guardado e importación del formato `.gba-project`.

## Estado y límites

El editor y la vista de prueba ejecutan una parte del modelo del juego. El exportador `.gba` sigue siendo experimental: dibuja la escena inicial como una imagen fija y no convierte todavía escenas, eventos, controles, música, animaciones o guardado en una ROM jugable.

La ROM de prueba incluye encabezado y código ARM generados por el proyecto, pero no la imagen de arranque oficial de Nintendo. Los arneses Java comprueban la estructura y lógica básica sin un emulador; no demuestran el arranque en consola ni en emulador. No se incluye emulador ni ROM comercial.

## Abrir en Android Studio

Abre la carpeta raíz del repositorio. El proyecto usa Java 17, Android Gradle Plugin 8.11.1 y `compileSdk 36`.

```sh
./gradlew assembleDebug
```

APK de depuración: `app/build/outputs/apk/debug/app-debug.apk`.

La aplicación consulta al abrir los tags semánticos y releases públicos de GitHub. Si encuentra una versión más nueva, muestra un aviso con un enlace a sus notas y archivos. Al subir un tag `vMAJOR.MINOR.PATCH`, el workflow de GitHub Actions compila y publica el APK de esa versión.

El workflow está preparado para firmar releases con una clave Android persistente. Requiere `ANDROID_SIGNING_KEYSTORE_BASE64`, `ANDROID_SIGNING_STORE_PASSWORD`, `ANDROID_SIGNING_KEY_ALIAS` y `ANDROID_SIGNING_KEY_PASSWORD` en **Settings → Secrets and variables → Actions** del repositorio. Las releases anteriores `v0.2.0` y `v0.3.0` usaron claves temporales diferentes; para pasar a la primera release con clave persistente hay que exportar los proyectos, desinstalar la versión anterior e instalar la nueva. Después, las versiones podrán actualizarse normalmente.

Para crear la clave una sola vez, ejecuta localmente (no subas el archivo al repositorio):

```sh
keytool -genkeypair -v -keystore gba-studio-release.jks -storetype JKS -alias gba-studio -keyalg RSA -keysize 2048 -validity 10000
base64 < gba-studio-release.jks | tr -d '\n'
```

Guarda la salida de Base64 como `ANDROID_SIGNING_KEYSTORE_BASE64`; guarda también la contraseña del almacén, el alias (`gba-studio`) y la contraseña de la clave en los otros tres secretos. Conserva una copia segura del `.jks`: todas las versiones futuras deben firmarse con esa misma clave. No compartas las contraseñas ni añadas el archivo `.jks` al repositorio.

## Ejecutar los arneses Java

Los arneses compilan el núcleo sin Android ni emulador:

```sh
./harnesses/run-harnesses.sh
```

Comprueban el formato JSON, los proyectos vacíos y las plantillas, el movimiento y los eventos, las tablas personalizadas, el combate por turnos, la comparación de versiones, la validación y la estructura del encabezado GBA.

## Flujo de creación

1. Pulsa **Crear juego vacío** para entrar directamente a una escena vacía; no hace falta seleccionar nada.
2. Si quieres una base de género, vuelve al inicio y abre **Ver plantillas de género**. La galería presenta tarjetas seleccionables para RPG de criaturas, plataformas y puzzle.
3. En **Escenas**, crea pantallas y coloca elementos en el lienzo.
4. En **Objetos**, edita los elementos de cada escena.
5. En **Datos**, define tablas, campos y registros propios para las mecánicas de tu juego.
6. En **Eventos**, combina disparadores y acciones; pulsa **Probar** para interactuar con el juego.
7. En **ROM**, guarda el proyecto editable o genera la ROM de escena experimental.

Los cambios se guardan automáticamente en el almacenamiento privado de la app. Usa **Guardar proyecto** para exportar una copia que puedas compartir.

## Estructura

- `app/`: interfaz Android nativa en Java, lienzo pixelado y acceso al selector de archivos de Android.
- `core/`: modelo de proyecto, tablas de datos, formato JSON, validador, runtime de prueba, simulador de combate y exportador GBA independiente de Android.
- `harnesses/`: programas Java ejecutables sin JUnit ni emulador.
- `docs/`: límites técnicos, arquitectura y decisiones tomadas.

## Fuente incluida

La fuente `Press Start 2P` se distribuye bajo SIL Open Font License 1.1; el archivo de licencia está junto a la fuente en `app/src/main/assets/fonts/PressStart2P-OFL.txt`.

## Inspiración técnica

Se consultó [Leonisaurov/GBA2APK](https://github.com/Leonisaurov/GBA2APK) para entender, en términos generales, la separación entre la aplicación Android y las piezas relacionadas con GBA. Este proyecto tiene un objetivo distinto: crear contenido original. No se copiaron sus fuentes, compilaciones, ROMs ni assets.
