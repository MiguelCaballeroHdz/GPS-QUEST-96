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

    private Mode mode;
    private boolean shownFull;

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
     * Cambio de estado del emulador (spec 016). En manual blindado
     * nunca cambia la vista (M10). En auto: BATTLE a pantalla
     * completa, MAP de vuelta al mapa; BOOT/INTRO no abren el mapa y
     * MENU/PAUSE no cambian la vista.
     *
     * @return vista a mostrar, o null si no cambia
     */
    public Boolean onEmulatorState(int stateCode) {
        if (isManual()) return null;
        switch (stateCode) {
            case STATE_BATTLE:
                shownFull = true;
                return Boolean.TRUE;
            case STATE_MAP:
                shownFull = false;
                return Boolean.FALSE;
            default:
                return null;
        }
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
