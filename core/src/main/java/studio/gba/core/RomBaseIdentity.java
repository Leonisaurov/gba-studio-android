package studio.gba.core;

import java.io.IOException;

/** Content identity only: never stores a path, URI, cartridge bytes, or provider grant. */
public final class RomBaseIdentity {
    public final long size;
    public final String sha256;

    public RomBaseIdentity(long size, String sha256) {
        if (size < 192 || size > 32L * 1024 * 1024 || sha256 == null || !sha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("La identidad de la ROM base no es válida.");
        this.size = size;
        this.sha256 = sha256;
    }

    public void requireMatch(RomBaseIdentity candidate) throws IOException {
        if (candidate == null || size != candidate.size || !sha256.equals(candidate.sha256))
            throw new IOException("No coincide con la ROM base guardada. Selecciona la copia exacta o desvincula la base desde Exportar.");
    }
}
