package com.gpsquest96.route;

/**
 * Permiso de paso a pie por casilla (spec 019, slice 1).
 * <p>
 * La autoridad es el propio juego: cada casilla tiene un byte de colisión
 * (pokecrystal, {@code constants/collision_constants.asm} +
 * {@code data/collision/collision_permissions.asm}, tabla
 * {@code TileCollisionTable}: cada entrada COLL_* es LANDTILE, WALLTILE o
 * WATERTILE). El lector C++ ({@code core/collision.cpp}) devuelve el byte
 * crudo; aquí solo se decide si se puede pisar a pie.
 * <p>
 * Conjunto verificado (PROVISIONAL hasta el volcado POCO de la 005, mismo
 * trato que {@code RouteValidator.mapIdOf}): solo se afirman transitables
 * los valores cuya entrada LANDTILE está documentada en la fuente citada:
 * <ul>
 *   <li>{@code $00 COLL_FLOOR} — suelo, LANDTILE.</li>
 *   <li>{@code $18 TALL_GRASS} — hierba alta, LANDTILE (el jugador la
 *       atraviesa a pie; ahí dispara la 009).</li>
 * </ul>
 * Bloqueados a pie: {@code $07 COLL_WALL} (WALLTILE) y {@code $29 WATER}
 * (WATERTILE, necesita Surf). Todo lo demás se trata como bloqueado: ante
 * la duda, no se inventa camino (M4). Cuando el volcado 005 pinne la tabla
 * completa de permisos, este es el único sitio que cambia.
 */
public final class CollisionPermission {

    /** Suelo (COLL_FLOOR $00): transitable a pie. */
    public static final int FLOOR = 0x00;
    /** Hierba alta (TALL_GRASS $18): transitable a pie. */
    public static final int TALL_GRASS = 0x18;
    /** Pared (COLL_WALL $07): bloqueada. */
    public static final int WALL = 0x07;
    /** Agua (WATER $29): bloqueada a pie (necesita Surf). */
    public static final int WATER = 0x29;

    private CollisionPermission() {
    }

    /**
     * true si el jugador puede pisar a pie una casilla con este byte de
     * colisión. Conservador por diseño: lo no listado es bloqueo (M4).
     */
    public static boolean isWalkableOnFoot(int collision) {
        int c = collision & 0xFF;
        return c == FLOOR || c == TALL_GRASS;
    }
}
