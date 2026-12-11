# Paridad APKC de Studio 0.51.0 (laboratorio)

La rama `studio-apkc-v051-qa` prueba el código exacto de la publicación
v0.51.0. APKC vuelve a compilar Java a DEX y empaqueta sus recursos. El
script de QA ya existente comprueba que las bibliotecas nativas coincidan
byte a byte con las de la referencia pública v0.47.0, y que el código
nativo y el motor GBA no hayan cambiado respecto de esa base. La descarga
de referencia y el código de APKC y Go se fijan por SHA-256.

En una instancia AOSP sin red, una instrumentación separada abre la
actividad normal de Studio. Llama a la misma entrada de compilación que
usa el editor con sus muestras existentes de C multifichero y de bloques.
Luego comprueba en mGBA el movimiento con la flecha derecha y el incremento
único de puntos al mantener A. No imita el compilador ni usa una ROM de
terceros. No pretende probar todos los gestos del editor ni el flujo de
parches, ya examinado por separado en el laboratorio Gradle.

La prueba usa otro ID de aplicación y una firma desechable por ejecución.
No adjunta ni publica APKs y no sustituye la compilación o firma de
producción, el canal de actualizaciones ni el paquete instalado.
