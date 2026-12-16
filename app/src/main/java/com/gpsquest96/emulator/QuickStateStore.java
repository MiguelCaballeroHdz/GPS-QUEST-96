package com.gpsquest96.emulator;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Almacén del save state rápido (encargo calle 12 dic, ítem 5).
 *
 * <p>Un archivo por juego en el directorio interno de la app, separado
 * del .sav de batería y del guardado geográfico. Escritura atómica
 * (temporal + rename con respaldo .bak, mismo patrón que el .sav
 * nativo): un kill a mitad de escritura nunca deja un estado truncado
 * como vigente.
 *
 * <p>Clase Java pura (solo java.io) para poder host-testearla: la
 * validación de cabecera (magic, versión, game code) se hace aquí en
 * Java y otra vez en nativo al aplicar; un estado corrupto o de otra
 * ROM se rechaza y el juego arranca normal desde SRAM.
 */
public final class QuickStateStore {

    static final byte[] MAGIC = {'G', 'P', 'S', 'Q', '9', '6', 'S', 'S'};
    static final int VERSION = 1;
    /** Cabecera: magic 8 + versión 4 (LE) + game code 4. */
    static final int HEADER_SIZE = 16;
    /** Tope sano: el estado real ronda 80 KB (VRAM+WRAM+SRAM). */
    static final int MAX_STATE_BYTES = 1024 * 1024;

    private final File dir;

    public QuickStateStore(File dir) {
        this.dir = dir;
    }

    /** Nombre de archivo seguro para un game code (solo [A-Za-z0-9_-]). */
    public static String fileNameFor(String gameCode) {
        StringBuilder sb = new StringBuilder("quickstate_");
        if (gameCode != null) {
            for (int i = 0; i < gameCode.length() && i < 8; i++) {
                char c = gameCode.charAt(i);
                sb.append((Character.isLetterOrDigit(c) || c == '-' || c == '_')
                        ? c : '_');
            }
        }
        if (sb.length() == "quickstate_".length()) {
            sb.append("unknown");
        }
        return sb.append(".bin").toString();
    }

    /**
     * ¿La cabecera corresponde a este juego? Magic, versión y game code
     * deben cuadrar; cualquier otra cosa se rechaza sin tocar la máquina.
     */
    public static boolean headerMatches(byte[] state, String gameCode) {
        if (state == null || state.length < HEADER_SIZE
                || state.length > MAX_STATE_BYTES) {
            return false;
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (state[i] != MAGIC[i]) {
                return false;
            }
        }
        int version = (state[8] & 0xFF) | ((state[9] & 0xFF) << 8)
                | ((state[10] & 0xFF) << 16) | ((state[11] & 0xFF) << 24);
        if (version != VERSION) {
            return false;
        }
        if (gameCode == null || gameCode.length() < 4) {
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if (state[12 + i] != (byte) gameCode.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    public boolean has(String gameCode) {
        return fileFor(gameCode).isFile();
    }

    /** Guarda el estado de forma atómica. Devuelve false si no se pudo. */
    public boolean write(String gameCode, byte[] state) {
        if (!headerMatches(state, gameCode)) {
            return false;
        }
        File target = fileFor(gameCode);
        File tmp = new File(dir, target.getName() + ".tmp");
        File bak = new File(dir, target.getName() + ".bak");
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return false;
            }
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(state);
                out.getFD().sync();
            }
            if (target.exists()) {
                if (bak.exists() && !bak.delete()) {
                    return false;
                }
                if (!target.renameTo(bak)) {
                    return false;
                }
            }
            if (!tmp.renameTo(target)) {
                // Restaurar el respaldo si el rename final falló.
                if (bak.exists()) {
                    bak.renameTo(target);
                }
                return false;
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Lee y valida el estado de este juego; si el principal está
     * corrupto prueba el respaldo .bak. Null si no hay nada válido.
     */
    public byte[] read(String gameCode) {
        byte[] state = readFile(fileFor(gameCode));
        if (headerMatches(state, gameCode)) {
            return state;
        }
        File bak = new File(dir, fileNameFor(gameCode) + ".bak");
        state = readFile(bak);
        return headerMatches(state, gameCode) ? state : null;
    }

    /** Borra el estado (reinicio de juego pedido por el jugador). */
    public void delete(String gameCode) {
        File target = fileFor(gameCode);
        target.delete();
        new File(dir, target.getName() + ".bak").delete();
        new File(dir, target.getName() + ".tmp").delete();
    }

    private File fileFor(String gameCode) {
        return new File(dir, fileNameFor(gameCode));
    }

    private static byte[] readFile(File file) {
        if (file == null || !file.isFile() || file.length() > MAX_STATE_BYTES) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) {
                    return null;
                }
                off += n;
            }
            return data;
        } catch (IOException e) {
            return null;
        }
    }
}
