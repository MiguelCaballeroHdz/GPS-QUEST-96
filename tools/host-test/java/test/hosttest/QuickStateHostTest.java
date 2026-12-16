package hosttest;

import com.gpsquest96.emulator.QuickStateStore;
import com.gpsquest96.ui.RomDisplayName;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

/**
 * Host test del save state rápido y del nombre visible de ROM
 * (encargo calle 12 dic, ítem 5): cabecera válida/inválida, escritura
 * atómica con respaldo, rechazo de otra ROM y de truncados, y nombre
 * de ROM sin directorios.
 */
public final class QuickStateHostTest {

    private static int checks = 0;
    private static int failures = 0;

    private static void check(boolean cond, String label) {
        checks++;
        if (!cond) {
            failures++;
            System.out.println("FAIL: " + label);
        }
    }

    private static byte[] makeState(String gameCode, int payload) {
        byte[] state = new byte[16 + payload];
        byte[] magic = {'G', 'P', 'S', 'Q', '9', '6', 'S', 'S'};
        System.arraycopy(magic, 0, state, 0, 8);
        state[8] = 1; // versión 1 LE
        for (int i = 0; i < 4; i++) {
            state[12 + i] = (byte) gameCode.charAt(i);
        }
        for (int i = 16; i < state.length; i++) {
            state[i] = (byte) (i * 7);
        }
        return state;
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("quickstate-test").toFile();
        QuickStateStore store = new QuickStateStore(dir);

        byte[] good = makeState("TST1", 1000);
        check(QuickStateStore.headerMatches(good, "TST1"), "cabecera válida");
        check(!QuickStateStore.headerMatches(good, "OTR0"), "otra ROM rechazada");
        check(!QuickStateStore.headerMatches(new byte[10], "TST1"), "truncado rechazado");
        check(!QuickStateStore.headerMatches(null, "TST1"), "nulo rechazado");
        byte[] badMagic = good.clone();
        badMagic[0] = 'X';
        check(!QuickStateStore.headerMatches(badMagic, "TST1"), "magic malo rechazado");
        byte[] badVersion = good.clone();
        badVersion[8] = 9;
        check(!QuickStateStore.headerMatches(badVersion, "TST1"), "versión mala rechazada");

        check(store.write("TST1", good), "escritura ok");
        check(store.has("TST1"), "has tras escribir");
        byte[] back = store.read("TST1");
        check(back != null && back.length == good.length
                && back[100] == good[100], "lectura round-trip");
        check(store.read("OTR0") == null, "sin estado de otra ROM");
        check(!store.write("OTR0", good), "no escribe estado de otra ROM");

        // Segunda escritura crea respaldo; corromper el principal cae al .bak.
        byte[] newer = makeState("TST1", 2000);
        check(store.write("TST1", newer), "segunda escritura ok");
        File main = new File(dir, QuickStateStore.fileNameFor("TST1"));
        try (FileOutputStream out = new FileOutputStream(main)) {
            out.write(new byte[]{1, 2, 3});
        }
        byte[] recovered = store.read("TST1");
        check(recovered != null && recovered.length == good.length,
                "respaldo .bak recupera el anterior");

        store.delete("TST1");
        check(!store.has("TST1") && store.read("TST1") == null, "borrado limpio");

        check(QuickStateStore.fileNameFor("TST1").equals("quickstate_TST1.bin"),
                "nombre de archivo");
        check(QuickStateStore.fileNameFor("../x").indexOf('/') < 0,
                "game code hostil sin separadores");
        check(QuickStateStore.fileNameFor(null).equals("quickstate_unknown.bin"),
                "game code nulo");

        // Nombre visible de ROM: jamás con directorios.
        check(RomDisplayName.fileNameOnly("/storage/emulated/0/roms/juego.gbc")
                .equals("juego.gbc"), "ruta unix");
        check(RomDisplayName.fileNameOnly("C:\\roms\\juego.gbc")
                .equals("juego.gbc"), "ruta windows");
        check(RomDisplayName.fileNameOnly(null).isEmpty(), "ruta nula");
        check(RomDisplayName.fileNameOnly("").isEmpty(), "ruta vacía");
        check(RomDisplayName.display("POKEMON CRYSTAL", "/x/y.gbc")
                .equals("POKEMON CRYSTAL"), "título de cabecera manda");
        check(RomDisplayName.display("  ", "/x/y.gbc").equals("y.gbc"),
                "sin título usa archivo");
        check(RomDisplayName.display(null, null).equals("Sin ROM"), "sin ROM");
        String shown = RomDisplayName.display(null, "/a/b/c.gbc");
        check(shown.indexOf('/') < 0 && shown.indexOf('\\') < 0,
                "nunca separadores en pantalla");

        System.out.println("QUICK STATE: " + checks + " checks, "
                + failures + " failures");
        if (failures > 0) {
            System.exit(1);
        }
    }
}
