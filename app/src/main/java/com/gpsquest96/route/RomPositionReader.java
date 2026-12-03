package com.gpsquest96.route;

/**
 * Lectura de solo lectura de la posición del jugador en los datos del usuario
 * (spec 004 §5.1, slice 3: doble validación en modo lectura).
 * <p>
 * No escribe memoria, no toca registros y no avanza {@code posicion}. El perfil
 * se deduce de la cabecera del archivo del usuario (tipo de cartucho con RTC =
 * familia 2; resto de cartuchos de la familia 1). Nunca se usa el nombre
 * comercial ni un offset de una partida concreta.
 */
public final class RomPositionReader {

    /** Acceso de solo lectura a la memoria de la familia de 8 bits. */
    public interface MemoryReader {
        int read(int address);
    }

    public enum Profile {
        GEN1, GEN2, UNKNOWN
    }

    /** Mapa + casilla actuales. {@code group} vale -1 en la familia 1. */
    public static final class Position {
        public final Profile profile;
        public final int group;
        public final int mapId;
        public final int x;
        public final int y;
        public final boolean valid;

        public Position(Profile profile, int group, int mapId, int x, int y, boolean valid) {
            this.profile = profile;
            this.group = group;
            this.mapId = mapId;
            this.x = x;
            this.y = y;
            this.valid = valid;
        }

        public String describe() {
            if (!valid) return "inválida(" + profile + ")";
            if (group >= 0) {
                return group + "/" + mapId + " " + y + "," + x;
            }
            return mapId + " " + y + "," + x;
        }
    }

    private static final int ADDR_TITLE = 0x134;
    private static final int ADDR_CART_TYPE = 0x147;

    // Familia 1: mapa del jugador (WRAM).
    private static final int GEN1_MAP = 0xD35E;
    private static final int GEN1_Y = 0xD361;
    private static final int GEN1_X = 0xD362;

    // Familia 2: grupo, mapa y casilla (WRAM).
    private static final int GEN2_GROUP = 0xDCB5;
    private static final int GEN2_MAP = 0xDCB6;
    private static final int GEN2_Y = 0xDCB7;
    private static final int GEN2_X = 0xDCB8;

    private RomPositionReader() {
    }

    /**
     * Perfil por cabecera: los cartuchos con RTC (MBC3+TIMER) son de la familia 2.
     * Si la cabecera aún no está cargada, el perfil es {@link Profile#UNKNOWN}.
     */
    public static Profile detectProfile(MemoryReader reader) {
        if (reader == null) return Profile.UNKNOWN;
        int cart = reader.read(ADDR_CART_TYPE) & 0xFF;
        int title0 = reader.read(ADDR_TITLE) & 0xFF;
        if (title0 == 0x00 && cart == 0x00) {
            return Profile.UNKNOWN;
        }
        if (cart == 0x0F || cart == 0x10) {
            return Profile.GEN2;
        }
        return Profile.GEN1;
    }

    /** Snapshot actual, sin escribir nada. */
    public static Position read(MemoryReader reader) {
        Profile profile = detectProfile(reader);
        if (profile == Profile.GEN1) {
            int map = reader.read(GEN1_MAP) & 0xFF;
            int y = reader.read(GEN1_Y) & 0xFF;
            int x = reader.read(GEN1_X) & 0xFF;
            return new Position(profile, -1, map, x, y, isValidMap(map));
        }
        if (profile == Profile.GEN2) {
            int group = reader.read(GEN2_GROUP) & 0xFF;
            int map = reader.read(GEN2_MAP) & 0xFF;
            int y = reader.read(GEN2_Y) & 0xFF;
            int x = reader.read(GEN2_X) & 0xFF;
            return new Position(profile, group, map, x, y,
                    group >= 1 && group <= 26 && isValidMap(map));
        }
        return new Position(profile, -1, 0, 0, 0, false);
    }

    private static boolean isValidMap(int map) {
        return map >= 1 && map <= 0xFF;
    }
}
