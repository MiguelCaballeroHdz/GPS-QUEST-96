package com.gpsquest96.route;

/**
 * Auto-desatorar + botón Desatorar (spec 019, slice 2; M6/M7).
 * <p>
 * Java puro, sin Android. Decide qué hacer cuando el sprite se atasca
 * (pasos reales sin cambio de posición ROM durante más de
 * {@link PathFollower#STUCK_AFTER_MS}) y cuando el jugador pulsa el
 * botón Desatorar. El cableado con el D-Pad vive en
 * {@code GameEngine} (auto) y {@code MainActivity} (botón): aquí solo
 * hay decisiones, para poder verificarlas con host tests.
 * <p>
 * Reglas (spec §3.5 y §4):
 * <ul>
 *   <li>M6 — auto-desatorar: un paso lateral (la primera dirección libre
 *       que no sea retroceder por el camino) + recalcular el camino.
 *       Una vez por atasco; si no hay salida, el sprite se pausa y se
 *       avisa (el recalcular y la pausa los hace {@code GameEngine}).</li>
 *   <li>M7 — botón Desatorar: un paso atrás por el camino, sin que el
 *       jugador camine hacia atrás en la vida real. Con enfriamiento
 *       entre usos: no se puede spamear.</li>
 * </ul>
 */
public final class UnstuckHandler {

    /** Enfriamiento del botón Desatorar entre usos (ms). */
    public static final long BUTTON_COOLDOWN_MS = 5000L;

    /** Resultado de pulsar el botón Desatorar. */
    public enum ButtonOutcome {
        /** El sprite dio un paso atrás por el camino. */
        STEPPED_BACK,
        /** El botón está en enfriamiento (no se puede spamear). */
        COOLDOWN,
        /** No hay camino activo (sin camino no hay paso atrás, M4). */
        NO_PATH,
        /** El camino existe pero aún no se consumió ningún paso. */
        NO_STEP,
        /** Modo Seguro (spec 019 M9): el sprite está pausado junto a una
         *  vía mayor; ni el botón lo mueve hasta alejarse. */
        SAFE_PAUSED
    }

    /** Resultado del botón: qué pasó + dirección a pulsar + enfriamiento restante. */
    public static final class ButtonPress {
        public final ButtonOutcome outcome;
        /** Dirección a pulsar en el D-Pad; solo con STEPPED_BACK. */
        public final Pathfinder.Direction direction;
        /** Enfriamiento restante (ms); solo con COOLDOWN. */
        public final long cooldownRemainingMs;

        private ButtonPress(ButtonOutcome outcome,
                Pathfinder.Direction direction, long cooldownRemainingMs) {
            this.outcome = outcome;
            this.direction = direction;
            this.cooldownRemainingMs = cooldownRemainingMs;
        }

        public static ButtonPress steppedBack(Pathfinder.Direction direction) {
            return new ButtonPress(ButtonOutcome.STEPPED_BACK, direction, 0);
        }

        public static ButtonPress coolingDown(long remainingMs) {
            return new ButtonPress(ButtonOutcome.COOLDOWN, null, remainingMs);
        }

        public static ButtonPress noPath() {
            return new ButtonPress(ButtonOutcome.NO_PATH, null, 0);
        }

        public static ButtonPress noStep() {
            return new ButtonPress(ButtonOutcome.NO_STEP, null, 0);
        }

        /** Spec 019 M9: pausado por Modo Seguro; el botón no mueve al sprite. */
        public static ButtonPress safePaused() {
            return new ButtonPress(ButtonOutcome.SAFE_PAUSED, null, 0);
        }
    }

    private long lastButtonUseMs = -1;

    /**
     * Paso lateral para el auto-desatorar (M6): la primera dirección
     * libre perpendicular a la dirección del camino. Nunca es retroceder
     * por el camino (eso es el botón, M7): las dos candidatas son los
     * giros de 90° sobre la dirección que se atasca, en orden fijo
     * (horario, luego antihorario). Sin dirección de referencia, la
     * primera transitable en orden fijo (arriba, abajo, izquierda,
     * derecha).
     *
     * @return la dirección lateral, o null si ninguna de las dos es
     *         transitable (entonces el sprite se pausa y se avisa).
     */
    public static Pathfinder.Direction lateralStep(CollisionGrid grid,
            int x, int y, Pathfinder.Direction forward) {
        if (grid == null) return null;
        if (forward == null) {
            Pathfinder.Direction[] order = {Pathfinder.Direction.UP,
                    Pathfinder.Direction.DOWN, Pathfinder.Direction.LEFT,
                    Pathfinder.Direction.RIGHT};
            for (Pathfinder.Direction d : order) {
                if (grid.isWalkable(x + d.dx, y + d.dy)) return d;
            }
            return null;
        }
        for (Pathfinder.Direction d : perpendiculars(forward)) {
            if (grid.isWalkable(x + d.dx, y + d.dy)) return d;
        }
        return null;
    }

    private static Pathfinder.Direction[] perpendiculars(Pathfinder.Direction forward) {
        switch (forward) {
            case UP:
                return new Pathfinder.Direction[]{Pathfinder.Direction.RIGHT,
                        Pathfinder.Direction.LEFT};
            case DOWN:
                return new Pathfinder.Direction[]{Pathfinder.Direction.LEFT,
                        Pathfinder.Direction.RIGHT};
            case LEFT:
                return new Pathfinder.Direction[]{Pathfinder.Direction.UP,
                        Pathfinder.Direction.DOWN};
            default: // RIGHT
                return new Pathfinder.Direction[]{Pathfinder.Direction.DOWN,
                        Pathfinder.Direction.UP};
        }
    }

    /** Enfriamiento restante del botón (ms); 0 si está listo. */
    public long cooldownRemainingMs(long nowMs) {
        if (lastButtonUseMs < 0) return 0;
        long left = BUTTON_COOLDOWN_MS - (nowMs - lastButtonUseMs);
        return left > 0 ? left : 0;
    }

    /**
     * Botón Desatorar (M7): un paso atrás por el camino, con
     * enfriamiento. El enfriamiento solo corre cuando el paso se da:
     * un intento fallido (sin camino, sin paso que deshacer, en
     * enfriamiento) no reinicia el temporizador.
     */
    public ButtonPress pressButton(PathFollower follower, long nowMs) {
        if (follower == null) return ButtonPress.noPath();
        long remaining = cooldownRemainingMs(nowMs);
        if (remaining > 0) return ButtonPress.coolingDown(remaining);
        Pathfinder.Direction back = follower.stepBack();
        if (back == null) return ButtonPress.noStep();
        lastButtonUseMs = nowMs;
        return ButtonPress.steppedBack(back);
    }
}
