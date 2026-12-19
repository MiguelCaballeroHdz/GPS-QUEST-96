package hosttest;

import com.gpsquest96.ui.ControlsPolicy;
import com.gpsquest96.ui.ControlsPolicy.JoystickAction;

/**
 * Host test de spec 019 slice 5 (controles automaticos en eventos).
 *
 * Cubre la regla de calle 2026-12-12: en GPS Real, un combate (o menu
 * o pausa) muestra el joystick y su tacto alimenta solo la cruceta;
 * en el mapa de GPS Real sigue oculto e ignorado; en Sofa nada cambia.
 */
public class ControlsPolicyHostTest {

    private static int checks = 0;

    private static void check(boolean cond, String what) {
        checks++;
        if (!cond) throw new AssertionError("FALLO: " + what);
    }

    public static void main(String[] args) {
        // needsDirectionalInput: batalla/menu/pausa si; mapa/boot/intro no.
        check(ControlsPolicy.needsDirectionalInput(true, false, false), "BATTLE pide input");
        check(ControlsPolicy.needsDirectionalInput(false, true, false), "MENU pide input");
        check(ControlsPolicy.needsDirectionalInput(false, false, true), "PAUSE pide input");
        check(!ControlsPolicy.needsDirectionalInput(false, false, false), "MAP/BOOT/INTRO no");

        // Visibilidad: el caso de calle es GPS Real + fix + combate.
        check(ControlsPolicy.joystickVisible(false, true, true),
                "GPS Real en combate: joystick visible");
        check(!ControlsPolicy.joystickVisible(false, true, false),
                "GPS Real en mapa: joystick oculto");
        check(ControlsPolicy.joystickVisible(false, false, false),
                "sin fix: visible desde el cuadro cero");
        check(ControlsPolicy.joystickVisible(true, true, false),
                "Sofa con fix en mapa: visible");
        check(ControlsPolicy.joystickVisible(true, false, true),
                "Sofa en combate: visible");

        // Enrutado del tacto.
        check(ControlsPolicy.joystickAction(true, false) == JoystickAction.MAP_AND_JOYPAD,
                "Sofa en mapa: mapa + cruceta");
        check(ControlsPolicy.joystickAction(true, true) == JoystickAction.MAP_AND_JOYPAD,
                "Sofa en combate: mapa + cruceta (sin cambio)");
        check(ControlsPolicy.joystickAction(false, true) == JoystickAction.JOYPAD_ONLY,
                "GPS Real en combate: solo cruceta, ni mapa ni pasos");
        check(ControlsPolicy.joystickAction(false, false) == JoystickAction.IGNORE,
                "GPS Real en mapa: tacto ignorado, manda la caminata");

        // Indicador de rumbo (spec 021, R5): solo en mapa GPS Real
        // con fix y sin evento; es la cara visible del joystick
        // oculto, sin tacto.
        check(ControlsPolicy.bearingIndicatorVisible(false, true, false),
                "GPS Real en mapa: indicador visible, joystick oculto");
        check(!ControlsPolicy.bearingIndicatorVisible(false, true, true),
                "GPS Real en combate: manda el joystick, sin indicador");
        check(!ControlsPolicy.bearingIndicatorVisible(false, false, false),
                "sin fix: sin indicador (entrada tactil)");
        check(!ControlsPolicy.bearingIndicatorVisible(true, true, false),
                "Sofa: sin indicador, el joystick es el control");

        System.out.println("ControlsPolicyHostTest OK (" + checks + " comprobaciones)");
    }
}
