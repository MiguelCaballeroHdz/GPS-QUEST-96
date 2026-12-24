package com.gpsquest96.ui;

/**
 * Politica de controles en pantalla (spec 019, slice 5; hallazgo de
 * calle 2026-12-12).
 *
 * Regla de Miguel: todo evento que pida input (combate, menu del
 * juego, pausa) muestra controles automaticamente, sin importar el
 * modo. El modo (GPS Real / Modo Sofa) solo decide como te mueves en
 * el mapa, no si puedes jugar.
 *
 * Antes de este slice la visibilidad del joystick dependia solo del
 * modo: en GPS Real quedaba oculto tambien en combate, y su listener
 * ignoraba el tacto fuera de Modo Sofa. Resultado en calle: combate
 * a pantalla completa sin cruceta; la unica salida era forzar Sofa.
 *
 * Java puro, sin Android: la MainActivity traduce su estado
 * (ControlMode + EmulatorState + fix) a estos booleanos y aplica el
 * resultado. Asi la regla se verifica en host sin POCO.
 */
public final class ControlsPolicy {

    private ControlsPolicy() {
    }

    /** Que hace el joystick cuando el jugador lo mueve. */
    public enum JoystickAction {
        /** Mueve la posicion simulada del mapa y alimenta la cruceta (Sofa). */
        MAP_AND_JOYPAD,
        /** Solo alimenta la cruceta de la ROM: ni mapa ni pasos (evento en GPS Real). */
        JOYPAD_ONLY,
        /** Ignorar el tacto (GPS Real en el mapa: manda la caminata). */
        IGNORE
    }

    /**
     * El estado del emulador pide input direccional del jugador.
     * BATTLE (elegir luchar/capturar/huir), MENU y PAUSE si; MAP no
     * (ahi manda el modo); BOOT/INTRO no (basta el pad A/B/START,
     * siempre visible). El dialogo con NPC hoy no tiene estado propio
     * en el motor: queda como limitacion conocida, no se inventa.
     */
    public static boolean needsDirectionalInput(boolean battle, boolean menu, boolean pause) {
        return battle || menu || pause;
    }

    /**
     * Joystick visible si: Modo Sofa, o todavia no hay fix GPS (entrada
     * tactil desde el cuadro cero), o hay un evento que pide input.
     */
    public static boolean joystickVisible(boolean sofaMode, boolean hasGpsFix,
                                          boolean needsInput) {
        return sofaMode || !hasGpsFix || needsInput;
    }

    /**
     * Indicador de rumbo no interactivo (spec 021, R5 aprobada por
     * Miguel el 2026-12-18): en mapa GPS Real con fix y sin evento
     * el joystick no se ve ni se mueve con el GPS; en su lugar va
     * un indicador que muestra la cardinal retenida por el
     * conductor por rumbo, para que cada atasco deje evidencia
     * visible en la caminata. No recibe tacto: en eventos manda el
     * joystick (slice 5) y en Sofa el joystick es el control.
     */
    public static boolean bearingIndicatorVisible(boolean sofaMode, boolean hasGpsFix,
                                          boolean needsInput) {
        return !sofaMode && hasGpsFix && !needsInput;
    }

    /**
     * Enrutado del tacto del joystick. En Sofa mueve mapa + cruceta
     * (comportamiento historico). En GPS Real con evento solo cruceta:
     * nunca toca la posicion simulada ni el podometro. En GPS Real en
     * el mapa se ignora aunque un toque residual llegue.
     */
    public static JoystickAction joystickAction(boolean sofaMode, boolean needsInput) {
        if (sofaMode) return JoystickAction.MAP_AND_JOYPAD;
        if (needsInput) return JoystickAction.JOYPAD_ONLY;
        return JoystickAction.IGNORE;
    }

    /**
     * Paso de la posicion simulada en Modo Sofa: joystick a lat/lon.
     * El joystick entrega y positivo hacia ABAJO en pantalla
     * (JoystickView: dy = touchY - centerY), asi que empujar hacia
     * arriba (y negativo) es norte: la latitud SUBE. Antes el
     * cableado sumaba +y a la latitud y el mapa caminaba al reves
     * en norte-sur mientras la cruceta de la ROM iba bien
     * (auditoria sesion GPS 2026-12-21, video de atasco 2026-12-20).
     * Devuelve {lat, lon} nuevos; sin magnitud devuelve el origen.
     */
    public static double[] sofaStep(double lat, double lon,
            float x, float y, double stepM) {
        double mag = Math.sqrt(x * x + y * y);
        if (mag == 0.0 || stepM == 0.0) return new double[]{lat, lon};
        double newLat = lat + (-y / mag * stepM) / 111320.0;
        double newLon = lon + (x / mag * stepM)
                / (111320.0 * Math.cos(Math.toRadians(lat)));
        return new double[]{newLat, newLon};
    }
}
