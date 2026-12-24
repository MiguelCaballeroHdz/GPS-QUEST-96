package com.gpsquest96.route;

/**
 * Conductor por rumbo GPS (spec 021, aprobada por Miguel el
 * 2026-12-18): el fallback que mueve al avatar en GPS Real mientras
 * no hay rejilla de colision pinneada (spec 005). Es transitorio
 * (R1): cuando la 005 pinne la rejilla, el camino de la 019 sera el
 * unico conductor y este fallback se retira (R6).
 * <p>
 * Revision 2026-12-23 (opcion 1 de Miguel): el arreglo del reloj
 * de atasco que nacio en el commit congelado 97e4c40 se rehace e
 * integra revisado aqui, no entra tal cual: adoptar cardinal por
 * histeresis no reinicia el reloj R3, y este conductor queda solo
 * como fallback declarado cuando la ruta oculta no tiene rejilla o
 * salida; con ruta oculta activa no pisa la cruceta.
 * <p>
 * Java puro, sin Android, estilo {@link UnstuckHandler}: aqui solo
 * se decide; el cableado con la cruceta vive en MainActivity, que
 * alimenta un tick por sync (1 s) con el rumbo del fix, si hay
 * movimiento real (velocidad/pasos) y la posicion ROM actual. Asi
 * las reglas se verifican en host sin POCO.
 * <p>
 * Reglas (spec 021):
 * <ul>
 *   <li>R2 — histeresis de cardinal: cambiar de cardinal exige
 *       cruzar la frontera por {@link #HYSTERESIS_MARGIN_DEG} o
 *       sostener el rumbo nuevo {@link #SUSTAIN_SYNCS} syncs
 *       seguidos. Un giro real de 90/180 grados cruza de sobra y
 *       desbloquea en el mismo sync; el temblor diagonal de +-5
 *       grados sobre una frontera no alterna la cardinal.</li>
 *   <li>R3 — anti-atasco del fallback: si la posicion ROM no cambia
 *       en {@link #STUCK_AFTER_MS} con cardinal presionada y
 *       movimiento real, se libera la cruceta {@link #RELEASE_MS}
 *       y se prueba la cardinal perpendicular hacia el rumbo real
 *       (nunca retroceder contra el sentido de caminata), una sola
 *       vez por atasco. Si la perpendicular tambien bloquea, el
 *       conductor se pausa hasta que el rumbo cambie
 *       {@link #RESUME_BEARING_CHANGE_DEG} grados: nunca se obliga
 *       a girar en la calle (Modo Seguro manda).</li>
 *   <li>R4 — sin rumbo valido no hay cardinal: se libera la
 *       cruceta. Prohibido el 180 por defecto de antes.</li>
 * </ul>
 * La R5 (indicador de rumbo no interactivo en mapa GPS Real) vive
 * en ControlsPolicy y MainActivity: este conductor expone la
 * cardinal retenida ({@link #retainedDirection()}) que el indicador
 * muestra como evidencia.
 */
public final class BearingDriver {

    /** R2: margen tras la frontera para cambiar de cardinal (grados). */
    public static final float HYSTERESIS_MARGIN_DEG = 10f;

    /** R2: syncs seguidos que sostienen un rumbo nuevo sin margen. */
    public static final int SUSTAIN_SYNCS = 2;

    /** R3: atasco = posicion ROM quieta este tiempo con cardinal (ms). */
    public static final long STUCK_AFTER_MS = 3000L;

    /** R3: liberacion de la cruceta antes de la perpendicular (ms). */
    public static final long RELEASE_MS = 300L;

    /** R3: cambio de rumbo que despierta al conductor pausado (grados). */
    public static final float RESUME_BEARING_CHANGE_DEG = 45f;

    /**
     * R3: una liberacion que no se retoma en este margen tras su fin
     * caduca (combate/modo en medio): no se presiona una perpendicular
     * vieja minutos despues; se adopta el rumbo actual limpio.
     */
    public static final long RELEASE_STALE_MS = 2000L;

    /** Que debe hacer la cruceta tras un tick. */
    public enum Action {
        /** Presionar la cardinal de {@link Output#direction}. */
        PRESS,
        /** Cruceta liberada (sin rumbo, sin movimiento o liberacion R3). */
        RELEASE,
        /** Conductor pausado por atasco doble (R3): cruceta liberada. */
        PAUSED
    }

    /** Resultado de un tick: accion + cardinal + proximo despertar. */
    public static final class Output {
        public final Action action;
        /** Cardinal a presionar; solo con PRESS. */
        public final Pathfinder.Direction direction;
        /**
         * Instante en que conviene volver a llamar a tick aunque no
         * haya sync nuevo (fin de la liberacion R3); -1 si no hace
         * falta despertar.
         */
        public final long wakeAtMs;

        private Output(Action action, Pathfinder.Direction direction, long wakeAtMs) {
            this.action = action;
            this.direction = direction;
            this.wakeAtMs = wakeAtMs;
        }

        static Output press(Pathfinder.Direction direction) {
            return new Output(Action.PRESS, direction, -1);
        }

        static Output release() {
            return new Output(Action.RELEASE, null, -1);
        }

        static Output releaseUntil(long wakeAtMs) {
            return new Output(Action.RELEASE, null, wakeAtMs);
        }

        static Output paused() {
            return new Output(Action.PAUSED, null, -1);
        }
    }

    private enum Phase {
        NORMAL,
        /** Liberacion R3 en curso, esperando para la perpendicular. */
        RELEASING,
        /** Probando la perpendicular del anti-atasco. */
        LATERAL,
        /** Pausado tras atasco doble, esperando cambio de rumbo. */
        PAUSED
    }

    private Phase phase = Phase.NORMAL;
    /** Cardinal retenida (la que se presiona en NORMAL/LATERAL). */
    private Pathfinder.Direction current;
    /** Candidata por histeresis aun sin margen ni sostenido. */
    private Pathfinder.Direction pending;
    private int pendingCount;

    private boolean hasRom;
    private int lastRomX;
    private int lastRomY;
    private int lastRomKey;
    /** Cuando se vio moverse la posicion ROM por ultima vez. */
    private long lastRomMoveMs = -1;
    /** Ya se gasto el intento anti-atasco de este atasco (R3). */
    private boolean stuckAttempted;

    private long releaseUntilMs = -1;
    private Pathfinder.Direction lateralDirection;
    /** Rumbo al disparar el anti-atasco: un giro real lo abandona. */
    private float lateralBearingDeg;
    /** Rumbo al entrar en pausa; el despertar exige alejarse de el. */
    private float pausedBearingDeg;
    /** La ultima salida fue PRESS (para ceder la cruceta en eventos). */
    private boolean pressing;

    /** Cardinal retenida ahora (la del indicador R5); null si ninguna. */
    public Pathfinder.Direction retainedDirection() {
        return pressing ? current : null;
    }

    /** true si la ultima salida presiona una cardinal. */
    public boolean isPressing() {
        return pressing;
    }

    /** true si el conductor esta pausado por atasco doble (R3). */
    public boolean isPaused() {
        return phase == Phase.PAUSED;
    }

    /** Vuelve al estado inicial: sin cardinal, sin atasco, sin pausa. */
    public void reset() {
        phase = Phase.NORMAL;
        current = null;
        pending = null;
        pendingCount = 0;
        hasRom = false;
        lastRomMoveMs = -1;
        stuckAttempted = false;
        releaseUntilMs = -1;
        lateralDirection = null;
        pressing = false;
    }

    /**
     * Un sync del conductor.
     *
     * @param nowMs reloj monotono de pared (ms) del llamador.
     * @param bearingValid false si el fix no trae rumbo derivable (R4).
     * @param bearingDeg rumbo 0-360 (0=N, 90=E, 180=S, 270=W); solo
     *        se lee si bearingValid.
     * @param moving movimiento real (velocidad/pasos): sin el no hay
     *        cardinal ni anti-atasco.
     * @param romValid false si la posicion ROM no se conoce: sin
     *        ella se conduce con histeresis pero no se detecta atasco.
     * @param romX casilla ROM x; romY casilla ROM y.
     * @param romKey clave opaca del mapa ROM: un cambio de mapa
     *        cuenta como movimiento (la posicion salto de mapa).
     */
    public Output tick(long nowMs, boolean bearingValid, float bearingDeg,
            boolean moving, boolean romValid, int romX, int romY, int romKey) {
        if (!moving) {
            // Sin movimiento real no hay cardinal ni atasco (R3 exige
            // pasos/velocidad reales): soltar y empezar limpio al
            // volver a caminar.
            reset();
            return Output.release();
        }
        if (!bearingValid) {
            // R4: sin rumbo valido no hay cardinal; se libera la
            // cruceta y la histeresis arranca limpia con el proximo
            // rumbo. El reloj de atasco tambien: sin presion no hay
            // atasco que contar.
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
            stuckAttempted = false;
            releaseUntilMs = -1;
            lateralDirection = null;
            pressing = false;
            noteRom(romValid, romX, romY, romKey, nowMs, false);
            return Output.release();
        }

        float bearing = normalize(bearingDeg);
        noteRom(romValid, romX, romY, romKey, nowMs, true);

        if (phase == Phase.PAUSED) {
            if (angularDiff(bearing, pausedBearingDeg) < RESUME_BEARING_CHANGE_DEG) {
                pressing = false;
                return Output.paused();
            }
            // El rumbo cambio de verdad: despertar y adoptar limpio.
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
            stuckAttempted = false;
            if (romValid) lastRomMoveMs = nowMs;
        }

        if (phase == Phase.RELEASING
                && nowMs - releaseUntilMs > RELEASE_STALE_MS) {
            // Liberacion caduca: entre el atasco y este tick hubo un
            // evento o un cambio de modo. La perpendicular vieja ya
            // no manda; se adopta limpio el rumbo de ahora.
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
            stuckAttempted = false;
            lateralDirection = null;
            releaseUntilMs = -1;
        }

        if (phase == Phase.RELEASING) {
            if (nowMs < releaseUntilMs) {
                pressing = false;
                return Output.releaseUntil(releaseUntilMs);
            }
            phase = Phase.LATERAL;
            current = lateralDirection;
            pending = null;
            pendingCount = 0;
            // La perpendicular tiene su propia ventana de atasco.
            if (romValid) lastRomMoveMs = nowMs;
            pressing = true;
            return Output.press(current);
        }

        if (phase == Phase.LATERAL && !romValid) {
            // Sin posicion ROM la sonda lateral no se puede juzgar:
            // se abandona y manda la histeresis normal.
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
        }

        if (phase == Phase.LATERAL
                && angularDiff(bearing, lateralBearingDeg)
                        >= RESUME_BEARING_CHANGE_DEG) {
            // Giro real durante la sonda: la perpendicular era para
            // el rumbo anterior. Se abandona y manda el rumbo nuevo
            // en este mismo sync (R2), sin esperar a que la sonda
            // cumpla su ventana de atasco.
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
            stuckAttempted = false;
            lateralDirection = null;
        }

        if (phase == Phase.LATERAL) {
            if (lastRomMoveMs >= 0
                    && nowMs - lastRomMoveMs >= STUCK_AFTER_MS) {
                // La perpendicular tambien bloquea: pausa hasta que
                // el rumbo cambie (R3). Sin obligar a girar: el
                // conductor espera, Miguel camina tranquilo.
                phase = Phase.PAUSED;
                pausedBearingDeg = bearing;
                current = null;
                pressing = false;
                return Output.paused();
            }
            pressing = true;
            return Output.press(current);
        }

        // NORMAL: histeresis de cardinal (R2).
        Pathfinder.Direction candidate = dominant(bearing);
        if (current == null) {
            current = candidate;
            pending = null;
            pendingCount = 0;
            // Cardinal recien adoptada: su ventana de atasco arranca
            // ahora (si no, una liberacion caduca redispararia el
            // anti-atasco en el mismo tick).
            if (romValid) lastRomMoveMs = nowMs;
        } else if (candidate == current) {
            pending = null;
            pendingCount = 0;
        } else if (marginBeyondBoundary(current, candidate, bearing)
                >= HYSTERESIS_MARGIN_DEG) {
            adopt(candidate, romValid, nowMs);
        } else if (pending == candidate) {
            pendingCount++;
            if (pendingCount >= SUSTAIN_SYNCS) {
                adopt(candidate, romValid, nowMs);
            }
        } else {
            pending = candidate;
            pendingCount = 1;
        }

        // Anti-atasco (R3): una sola vez por atasco.
        if (romValid && lastRomMoveMs >= 0 && !stuckAttempted
                && nowMs - lastRomMoveMs >= STUCK_AFTER_MS) {
            stuckAttempted = true;
            lateralDirection = perpendicularToward(current, bearing);
            lateralBearingDeg = bearing;
            phase = Phase.RELEASING;
            releaseUntilMs = nowMs + RELEASE_MS;
            pressing = false;
            return Output.releaseUntil(releaseUntilMs);
        }

        pressing = true;
        return Output.press(current);
    }

    /**
     * Adopta una cardinal nueva por histeresis. NO reinicia el reloj
     * de atasco: ese reloj mide la inmovilidad ROM, no la edad de la
     * cardinal. Reiniciarlo aqui dejaba el anti-atasco sin disparar
     * cuando el rumbo urbano oscilaba tras una frontera (adoptar
     * cada 1-2 syncs contra arboles/NPC, video 2026-12-23): la
     * posicion ROM quieta 3 s con movimiento real dispara R3 aunque
     * la cardinal retenida haya cambiado en el camino. La adopcion
     * inicial (current == null: arranque, liberacion caduca, pausa
     * despertada) si arranca su ventana en tick().
     */
    private void adopt(Pathfinder.Direction candidate, boolean romValid, long nowMs) {
        current = candidate;
        pending = null;
        pendingCount = 0;
    }

    /**
     * Registra la posicion ROM. Un cambio de casilla o de mapa es
     * movimiento: rearma el reloj de atasco y cierra el episodio
     * (la perpendicular funciono, o la pausa ya no tiene sentido).
     * Sin posicion valida no hay deteccion de atasco.
     */
    private void noteRom(boolean romValid, int romX, int romY, int romKey,
            long nowMs, boolean countMovement) {
        if (!romValid) {
            hasRom = false;
            lastRomMoveMs = -1;
            return;
        }
        boolean moved = !hasRom || romX != lastRomX || romY != lastRomY
                || romKey != lastRomKey;
        hasRom = true;
        lastRomX = romX;
        lastRomY = romY;
        lastRomKey = romKey;
        if (!moved) return;
        lastRomMoveMs = nowMs;
        stuckAttempted = false;
        if (!countMovement) return;
        if (phase == Phase.LATERAL) {
            // La perpendicular movio al sprite: atasco resuelto. La
            // perpendicular fue una sonda de un paso, no la nueva
            // cardinal: se adopta limpio la dominante del rumbo.
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
        } else if (phase == Phase.PAUSED) {
            phase = Phase.NORMAL;
            current = null;
            pending = null;
            pendingCount = 0;
        }
    }

    /** Cardinal dominante de un rumbo (mismos cuadrantes que la cruceta). */
    public static Pathfinder.Direction dominant(float bearingDeg) {
        float b = normalize(bearingDeg);
        if (b >= 315f || b < 45f) return Pathfinder.Direction.UP;
        if (b >= 45f && b < 135f) return Pathfinder.Direction.RIGHT;
        if (b >= 135f && b < 225f) return Pathfinder.Direction.DOWN;
        return Pathfinder.Direction.LEFT;
    }

    /**
     * Perpendicular hacia el rumbo real (R3): de las dos
     * perpendiculares a la cardinal atascada, la cuyo centro esta
     * mas cerca del rumbo; en empate, la horaria (mismo orden fijo
     * que el paso lateral de la 019). Nunca es retroceder.
     */
    public static Pathfinder.Direction perpendicularToward(
            Pathfinder.Direction stuck, float bearingDeg) {
        Pathfinder.Direction clockwise = rotateClockwise(stuck);
        Pathfinder.Direction counter = rotateClockwise(rotateClockwise(clockwise));
        float bearing = normalize(bearingDeg);
        float toClockwise = angularDiff(bearing, centerDeg(clockwise));
        float toCounter = angularDiff(bearing, centerDeg(counter));
        return toClockwise <= toCounter ? clockwise : counter;
    }

    /**
     * Grados que el rumbo ya entro en el sector de la candidata
     * pasando la frontera compartida con la retenida. Con la
     * candidata opuesta (giro de 180) el margen es maximo: el giro
     * real desbloquea en el acto (R2).
     */
    static float marginBeyondBoundary(Pathfinder.Direction current,
            Pathfinder.Direction candidate, float bearingDeg) {
        int cur = sectorIndex(current);
        int cand = sectorIndex(candidate);
        if (cand == (cur + 2) % 4) return 90f;
        float bearing = normalize(bearingDeg);
        if (cand == (cur + 1) % 4) {
            // Vecina horaria: la frontera es el inicio de su sector.
            return normalize(bearing - (centerDeg(candidate) - 45f));
        }
        // Vecina antihoraria: la frontera es el fin de su sector.
        return normalize((centerDeg(candidate) + 45f) - bearing);
    }

    private static Pathfinder.Direction rotateClockwise(Pathfinder.Direction d) {
        switch (d) {
            case UP: return Pathfinder.Direction.RIGHT;
            case RIGHT: return Pathfinder.Direction.DOWN;
            case DOWN: return Pathfinder.Direction.LEFT;
            default: return Pathfinder.Direction.UP;
        }
    }

    private static int sectorIndex(Pathfinder.Direction d) {
        switch (d) {
            case UP: return 0;
            case RIGHT: return 1;
            case DOWN: return 2;
            default: return 3;
        }
    }

    private static float centerDeg(Pathfinder.Direction d) {
        return sectorIndex(d) * 90f;
    }

    private static float normalize(float deg) {
        float b = deg % 360f;
        return b < 0f ? b + 360f : b;
    }

    private static float angularDiff(float a, float b) {
        float d = normalize(a - b);
        return d > 180f ? 360f - d : d;
    }
}

