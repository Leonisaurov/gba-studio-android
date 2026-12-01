package studio.gba.harness;

import studio.gba.core.VersionTag;

public final class UpdateVersionHarness {
    public static void main(String[] args) {
        check(VersionTag.isNewer("v0.3.0", "0.2.9"), "Debe detectar una versión posterior con prefijo v.");
        check(VersionTag.isNewer("0.10.0", "0.9.9"), "Las partes numéricas se comparan como números.");
        check(!VersionTag.isNewer("v0.2.0", "0.2.0"), "La misma versión no debe ofrecerse como actualización.");
        check(!VersionTag.isNewer("v0.1.9", "0.2.0"), "Una versión anterior no debe mostrarse como actualización.");
        check(!VersionTag.isNewer("latest", "0.2.0"), "Las etiquetas sin versión semántica deben ignorarse.");
        System.out.println("UpdateVersionHarness: OK — comparación de tags de versión.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
