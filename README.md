# GBA Studio

Editor Android en español para crear juegos originales con estética Game Boy Advance. Permite abrir un proyecto de ejemplo, crear uno desde cero, diseñar escenas de 240 × 160, colocar personajes y objetos, conectar eventos visuales y probar el movimiento en una vista previa táctil.

## Estado

Este repositorio contiene un **prototipo funcional de editor**. La edición y el formato `.gba-project` ya funcionan. El exportador `.gba` es experimental: renderiza la escena inicial como una imagen fija; todavía no compila los eventos en una ROM jugable, ni incluye música, animaciones o soporte de guardado.

La ROM de prueba tiene encabezado y código ARM generados por el proyecto, pero no incluye la imagen de arranque oficial de Nintendo. El arnés Java comprueba la estructura del archivo; no comprueba que arranque en una consola ni en un emulador. No se incluye un emulador ni una ROM comercial.

## Abrir en Android Studio

Abre la carpeta raíz del repositorio. El proyecto usa Java 17, Android Gradle Plugin 8.11.1 y `compileSdk 36`.

```sh
./gradlew assembleDebug
```

APK de depuración: `app/build/outputs/apk/debug/app-debug.apk`.

## Ejecutar los arneses Java

Los arneses compilan el núcleo sin Android ni emulador:

```sh
./harnesses/run-harnesses.sh
```

Cubren el guardado y la lectura JSON, el movimiento y los eventos, la validación del proyecto y la estructura del encabezado GBA.

## Flujo de creación

1. Crea un juego o abre el proyecto de ejemplo.
2. En **Escenas**, elige una escena, toca un tipo de elemento y colócalo en el lienzo. Arrastra objetos para moverlos.
3. En **Objetos**, revisa lo que hay en la escena.
4. En **Lógica**, crea diálogos, banderas, movimientos y transiciones.
5. Pulsa **Probar** para usar la cruceta virtual y activar interacciones.
6. En **Exportar**, guarda el proyecto editable o genera una ROM de escena experimental.

Los proyectos se guardan automáticamente en el almacenamiento privado de la app. Para sacar una copia del teléfono, usa **Guardar proyecto**.

## Estructura

- `app/`: interfaz Android nativa en Java, lienzo pixelado y acceso al selector de archivos de Android.
- `core/`: modelo de proyecto, formato JSON, validador, runtime de prueba y exportador GBA independiente de Android.
- `harnesses/`: programas Java ejecutables sin JUnit ni emulador.
- `docs/`: límites técnicos, arquitectura y decisiones tomadas.

## Inspiración técnica

Se consultó [Leonisaurov/GBA2APK](https://github.com/Leonisaurov/GBA2APK) para entender su separación entre la aplicación Android y las piezas relacionadas con GBA. Este proyecto parte de otro objetivo: **crear contenido original**, no convertir ni incluir ROMs existentes. No se copiaron sus fuentes, compilaciones, ROMs ni assets.
