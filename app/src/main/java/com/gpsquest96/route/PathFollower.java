package com.gpsquest96.route;

import java.util.List;

/**
 * Seguidor del camino de la spec 019, slice 1 (GPS = avance).
 * <p>
 * Java puro, sin Android. Guarda el camino activo (lista de direcciones
 * de {@link Pathfinder}) y lo consume de uno en uno: cada paso real del
 * podómetro consume la siguiente dirección (M3). Sin camino no hay avance
 * por GPS: el sprite espera.
 * <p>
 * También lleva la señal de atasco para el slice 2 (M6): si llegan pasos
 * pero la posición ROM no cambia durante más de {@link #STUCK_AFTER_MS},
 * el sprite está atascado. El slice 2 añade encima el auto-desatorar
 * (un intento por atasco, {@link #hasUnstickAttempt}) y el paso atrás
 * ({@link #stepBack}) del botón Desatorar (M7).
 */
public final class PathFollower {

    /** Atasco (M6): pasos sin cambio de posición ROM durante más de 3 s. */
    public static final long STUCK_AFTER_MS = 3000L;

    private final CollisionGrid grid;
    private final List<Pathfinder.Direction> path;
    private final int startX;
    private final int startY;
    private final int destX;
    private final int destY;
    private int index;

    // Señal de atasco (slice 2): última posición ROM vista y cuándo se movió.
    private int lastRomX;
    private int lastRomY;
    private long lastRomMoveMs = -1;
    private boolean hasRomPosition;

    // Slice 2 (M6): true si ya se intentó el auto-desatorar en el atasco
    // actual. Una vez por atasco: se rearma cuando la posición ROM vuelve
    // a cambiar (el sprite se movió) o al fijar un camino nuevo.
    private boolean unstickAttempted;

    public PathFollower(CollisionGrid grid, List<Pathfinder.Direction> path,
            int startX, int startY, int destX, int destY) {
        if (grid == null) throw new IllegalArgumentException("sin rejilla");
        if (path == null) throw new IllegalArgumentException("sin camino");
        this.grid = grid;
        this.path = path;
        this.startX = startX;
        this.startY = startY;
        this.destX = destX;
        this.destY = destY;
        this.index = 0;
    }

    /** Rejilla del mapa sobre la que se calculó el camino. */
    public CollisionGrid grid() {
        return grid;
    }

    /** Destino del camino (casilla). */
    public int destX() {
        return destX;
    }

    /** Destino del camino (casilla). */
    public int destY() {
        return destY;
    }

    /** Direcciones que quedan por consumir. */
    public int remaining() {
        return path.size() - index;
    }

    /** true si el camino se consumió entero (se llegó al destino). */
    public boolean isFinished() {
        return index >= path.size();
    }

    /**
     * Consume la siguiente dirección del camino (un paso real = una
     * dirección, M3). null si no queda camino (terminado).
     */
    public Pathfinder.Direction consumeStep() {
        if (isFinished()) return null;
        return path.get(index++);
    }

    /**
     * Dirección que se consumiría con el siguiente paso, sin consumirla
     * (slice 2: el auto-desatorar la usa como referencia del atasco).
     * null si el camino está terminado.
     */
    public Pathfinder.Direction nextDirection() {
        if (isFinished()) return null;
        return path.get(index);
    }

    /**
     * Última dirección consumida, o null si aún no se consumió ninguna
     * (slice 2: el botón Desatorar retrocede sobre ella).
     */
    public Pathfinder.Direction lastDirection() {
        if (index <= 0) return null;
        return path.get(index - 1);
    }

    /**
     * Un paso atrás por el camino (slice 2, M7): deshace la última
     * dirección consumida y devuelve su opuesta para pulsar el D-Pad.
     * El siguiente paso real vuelve a consumir la dirección deshecha,
     * así que el sprite retoma el camino hacia adelante. null si aún
     * no se consumió ningún paso.
     */
    public Pathfinder.Direction stepBack() {
        if (index <= 0) return null;
        index--;
        return path.get(index).opposite();
    }

    /** true si ya se intentó el auto-desatorar en el atasco actual (M6). */
    public boolean hasUnstickAttempt() {
        return unstickAttempted;
    }

    /** Marca el intento de auto-desatorar del atasco actual (una vez por atasco). */
    public void markUnstickAttempted() {
        unstickAttempted = true;
    }
    public int[] currentTile() {
        int x = startX;
        int y = startY;
        for (int i = 0; i < index; i++) {
            Pathfinder.Direction d = path.get(i);
            x += d.dx;
            y += d.dy;
        }
        return new int[]{x, y};
    }

    /**
     * true si el mapa actual ya no es el del camino: el camino muere y
     * hay que recalcular (spec §3.4: recálculo al cambiar de mapa).
     */
    public boolean isStaleForMap(int group, int map) {
        return grid.group != group || grid.map != map;
    }

    /**
     * Registra la posición ROM actual (casilla del jugador). Si cambió
     * desde la última, el sprite se movió: se rearma el temporizador de
     * atasco y se rearma el intento de auto-desatorar (el atasco terminó;
     * un atasco futuro tiene su propio intento, M6).
     */
    public void noteRomPosition(int x, int y, long nowMs) {
        if (!hasRomPosition || x != lastRomX || y != lastRomY) {
            lastRomX = x;
            lastRomY = y;
            lastRomMoveMs = nowMs;
            hasRomPosition = true;
            unstickAttempted = false;
        }
    }

    /**
     * Milisegundos sin cambio de posición ROM, o -1 si aún no se ha visto
     * ninguna posición. El slice 2 lo compara con {@link #STUCK_AFTER_MS}.
     */
    public long millisWithoutRomMovement(long nowMs) {
        if (!hasRomPosition) return -1;
        return nowMs - lastRomMoveMs;
    }

    /** true si la señal de atasco está activa (M6): más de 3 s parado. */
    public boolean isStuck(long nowMs) {
        long quiet = millisWithoutRomMovement(nowMs);
        return quiet >= STUCK_AFTER_MS;
    }
}
