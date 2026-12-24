package com.gpsquest96.ui;

/**
 * Spec 019, slice 4 (M10): contrato de modo de vista, Java puro.
 * <p>
 * Dos modos explícitos:
 * <ul>
 *   <li>{@link Mode#MAPA_AUTO} (por defecto): las transiciones las manda
 *       el estado del emulador — batalla/interacción a pantalla completa,
 *       mundo abierto de vuelta al mapa, todo sin tocar nada.</li>
 *   <li>{@link Mode#EMULADOR_MANUAL} (elegido por el jugador con el
 *       conmutador de vista): blindado. Ningún cambio de estado del
 *       emulador cambia la vista; solo el jugador vuelve al mapa (y al
 *       volver, reentra en modo auto).</li>
 * </ul>
 * La elección manual/auto es un ajuste del usuario que persiste fuera
 * de esta clase (MainActivity la guarda en prefs junto a la vista
 * elegida); las transiciones automáticas nunca deben pisar esa
 * elección persistida. Esta clase solo decide: devuelve la vista a
 * mostrar ({@code Boolean.TRUE} = emulador a pantalla completa,
 * {@code Boolean.FALSE} = mapa) o {@code null} si la vista no cambia.
 * <p>
 * Los códigos de estado coinciden con el enum nativo y con
 * {@code GameEngine.EmulatorState.ordinal()}: BOOT=0, INTRO=1, MAP=2,
 * BATTLE=3, MENU=4, PAUSE=5.
 */
public final class ViewModeContract {

    public enum Mode {
        /** Modo mapa automático: el estado del emulador manda la vista. */
        MAPA_AUTO,
        /** Modo emulador manual blindado: solo el jugador cambia la vista. */
        EMULADOR_MANUAL
    }

    public static final int STATE_BOOT = 0;
    public static final int STATE_INTRO = 1;
    public static final int STATE_MAP = 2;
    public static final int STATE_BATTLE = 3;
    public static final int STATE_MENU = 4;
    public static final int STATE_PAUSE = 5;

    // Histéresis anti-parpadeo (encargo calle 12 dic, ítem 6): la
    // vista obedece estados SOSTENIDOS, no frames sueltos. BATTLE abre
    // tras 2 frames seguidos; MAP solo devuelve al mapa tras 25 frames
    // seguidos (~0,4 s). El candado de encuentro ignora MAP hasta ver
    // el primer BATTLE estable (con caducidad de seguridad).
    static final int BATTLE_FRAMES_TO_OPEN = 2;
    static final int MAP_FRAMES_TO_CLOSE = 25;
    static final int ENCOUNTER_LOCK_MAX_FRAMES = 1800; // ~30 s

    private Mode mode;
    private boolean shownFull;
    private int consecutiveBattle = 0;
    private int consecutiveMap = 0;
    private boolean encounterLock = false;
    private int encounterLockFrames = 0;

    public ViewModeContract(Mode mode, boolean shownFull) {
        this.mode = (mode == null) ? Mode.MAPA_AUTO : mode;
        // El modo manual es, por definición, el emulador a pantalla
        // completa elegido por el jugador: nunca arranca en el mapa.
        this.shownFull = (this.mode == Mode.EMULADOR_MANUAL) || shownFull;
    }

    /**
     * Estado inicial al abrir la app. Si el jugador dejó elegido el
     * emulador manual, se restaura blindado a pantalla completa. En
     * modo auto, con ROM la intro manda a pantalla completa (y el
     * primer estado MAP volverá solo al mapa); sin ROM, mapa.
     */
    public static ViewModeContract restored(boolean manualPersisted,
            boolean romLoaded) {
        if (manualPersisted) {
            return new ViewModeContract(Mode.EMULADOR_MANUAL, true);
        }
        return new ViewModeContract(Mode.MAPA_AUTO, romLoaded);
    }

    public Mode mode() {
        return mode;
    }

    public boolean isManual() {
        return mode == Mode.EMULADOR_MANUAL;
    }

    /** Vista que se está mostrando: true = emulador completo, false = mapa. */
    public boolean shownFull() {
        return shownFull;
    }

    /**
     * Muestra por frame del estado del emulador (spec 016 + ítem 6).
     * Debe llamarse una vez por frame renderizado: la histéresis
     * cuenta frames consecutivos. En manual blindado nunca cambia la
     * vista (M10). En auto: BATTLE sostenido abre el emulador, MAP
     * sostenido devuelve al mapa; BOOT/INTRO/MENU/PAUSE reinician los
     * contadores sin cambiar la vista. Devuelve la vista solo cuando
     * CAMBIA (null si se queda como está).
     *
     * @return vista a mostrar si cambia, o null
     */
    public Boolean onEmulatorState(int stateCode) {
        if (isManual()) return null;
        switch (stateCode) {
            case STATE_BATTLE:
                consecutiveBattle++;
                consecutiveMap = 0;
                if (encounterLock) {
                    encounterLockFrames++;
                    if (consecutiveBattle >= BATTLE_FRAMES_TO_OPEN) {
                        encounterLock = false; // batalla estable: candado fuera
                    }
                }
                if (!shownFull && consecutiveBattle >= BATTLE_FRAMES_TO_OPEN) {
                    shownFull = true;
                    return Boolean.TRUE;
                }
                return null;
            case STATE_MAP:
                consecutiveMap++;
                consecutiveBattle = 0;
                if (encounterLock) {
                    // Encuentro inyectado: ignorar MAP hasta el primer
                    // BATTLE estable (la animación de entrada clasifica
                    // MAP unos frames). Caducidad de seguridad: si la
                    // batalla nunca llega, el candado no atrapa la vista.
                    if (++encounterLockFrames < ENCOUNTER_LOCK_MAX_FRAMES) {
                        return null;
                    }
                    encounterLock = false;
                }
                if (shownFull && consecutiveMap >= MAP_FRAMES_TO_CLOSE) {
                    shownFull = false;
                    return Boolean.FALSE;
                }
                return null;
            default:
                consecutiveBattle = 0;
                consecutiveMap = 0;
                return null;
        }
    }

    private void resetHysteresis() {
        consecutiveBattle = 0;
        consecutiveMap = 0;
        encounterLock = false;
        encounterLockFrames = 0;
    }

    /**
     * Encuentro salvaje inyectado (009): en auto abre el emulador a
     * pantalla completa; en manual ya está ahí y no se toca nada.
     *
     * @return vista a mostrar, o null si no cambia
     */
    public Boolean onWildEncounter() {
        if (isManual()) return null;
        shownFull = true;
        encounterLock = true;
        encounterLockFrames = 0;
        consecutiveBattle = 0;
        consecutiveMap = 0;
        return Boolean.TRUE;
    }

    /**
     * ROM recién cargada por el jugador: la intro manda a pantalla
     * completa. En manual ya está ahí; la elección persistida no se
     * toca en ningún caso (esto no es una elección de vista).
     *
     * @return vista a mostrar, o null si no cambia
     */
    public Boolean onRomLoaded() {
        if (isManual()) return null;
        shownFull = true;
        resetHysteresis();
        return Boolean.TRUE;
    }

    /**
     * El jugador pulsa el conmutador de vista. Desde el mapa entra en
     * emulador manual blindado; desde el emulador vuelve al mapa y
     * reentra en modo auto (las transiciones vuelven a ser
     * automáticas). Es la única vía de salir del blindaje.
     *
     * @return vista a mostrar (nunca null)
     */
    public Boolean onPlayerToggle() {
        resetHysteresis();
        if (shownFull) {
            mode = Mode.MAPA_AUTO;
            shownFull = false;
        } else {
            mode = Mode.EMULADOR_MANUAL;
            shownFull = true;
        }
        return shownFull;
    }
}
