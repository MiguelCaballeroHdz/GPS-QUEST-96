package com.gpsquest96.route;

/**
 * Rejilla de colisión del mapa actual (spec 019, slice 1).
 * <p>
 * Un byte de colisión por casilla, en orden de filas (y * width + x), tal
 * como lo devuelve el propio juego ({@code GetCoordTileCollision}:
 * casilla → byte). Las coordenadas son casillas del mapa (las mismas que
 * {@code RomPositionReader} lee en 0xDCB7/0xDCB8 y que
 * {@code EmulatorBridge.getCurrentMap()} devuelve como y,x).
 * <p>
 * La rejilla la localiza el lector C++ ({@code core/collision.cpp}); sin
 * datos de colisión validados no hay rejilla (M4) y nunca se fabrica una.
 * PROVISIONAL hasta el volcado POCO de la 005: si el volcado muestra que
 * las coordenadas de 0xDCB7/0xDCB8 son bloques (4x4 casillas) y no
 * casillas, el origen se convierte en un solo sitio
 * ({@code GameEngine.setPathDestination}).
 */
public final class CollisionGrid {

    public final int group;
    public final int map;
    public final int width;
    public final int height;
    private final byte[] cells;

    /**
     * @param group  grupo de mapa (wMapGroup, 1..26)
     * @param map    número de mapa (wMapNumber, 1..255)
     * @param width  casillas de ancho (1..256)
     * @param height casillas de alto (1..256)
     * @param cells  width*height bytes de colisión, por filas
     */
    public CollisionGrid(int group, int map, int width, int height, byte[] cells) {
        if (group < 1 || group > 26 || map < 1 || map > 255) {
            throw new IllegalArgumentException("mapa inválido: " + group + "/" + map);
        }
        if (width < 1 || width > 256 || height < 1 || height > 256) {
            throw new IllegalArgumentException("dimensiones inválidas: " + width + "x" + height);
        }
        if (cells == null || cells.length != width * height) {
            throw new IllegalArgumentException("celdas inválidas: se esperaban "
                    + (width * height) + ", llegaron "
                    + (cells == null ? 0 : cells.length));
        }
        this.group = group;
        this.map = map;
        this.width = width;
        this.height = height;
        this.cells = cells.clone();
    }

    /** true si (x, y) cae dentro de la rejilla. */
    public boolean inBounds(int x, int y) {
        return x >= 0 && x < width && y >= 0 && y < height;
    }

    /** Byte de colisión de la casilla, o -1 fuera de la rejilla. */
    public int cell(int x, int y) {
        if (!inBounds(x, y)) return -1;
        return cells[y * width + x] & 0xFF;
    }

    /** true si la casilla existe y se puede pisar a pie (M4: sin inventar). */
    public boolean isWalkable(int x, int y) {
        int c = cell(x, y);
        return c >= 0 && CollisionPermission.isWalkableOnFoot(c);
    }

    /** Copia defensiva de las celdas, por filas. */
    public byte[] cellsCopy() {
        return cells.clone();
    }

    @Override
    public String toString() {
        return "CollisionGrid " + group + "/" + map + " " + width + "x" + height;
    }
}
