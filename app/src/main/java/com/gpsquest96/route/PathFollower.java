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
 * el sprite está atascado. Este slice solo expone la señal; el
 * auto-desatorar y el botón Desatorar son el slice 2.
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
     * Casilla en la que el seguidor cree que está el jugador, según las
     * direcciones ya consumidas. Sirve para re-sincronizar tras un
     * recálculo y para los host tests.
     */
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
     * atasco.
     */
    public void noteRomPosition(int x, int y, long nowMs) {
        if (!hasRomPosition || x != lastRomX || y != lastRomY) {
            lastRomX = x;
            lastRomY = y;
            lastRomMoveMs = nowMs;
            hasRomPosition = true;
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
