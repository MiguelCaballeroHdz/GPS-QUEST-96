package hosttest;

import com.gpsquest96.gps.OsmAccumulator;
import com.gpsquest96.gps.OsmDataFetcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Host test de la costura del acumulador OSM (encargo calle 12 dic,
 * ítem 4): ante la misma identidad se conserva la geometría más
 * larga (una calle recortada por un corredor se completa con la del
 * corredor vecino), sin duplicar y conservando el orden de llegada.
 */
public final class OsmAccumulatorHostTest {

    private static int checks = 0;
    private static int failures = 0;

    private static void check(boolean cond, String label) {
        checks++;
        if (!cond) {
            failures++;
            System.out.println("FAIL: " + label);
        }
    }

    private static OsmDataFetcher.OsmElement way(long id, int points) {
        double[] lats = new double[points];
        double[] lons = new double[points];
        for (int i = 0; i < points; i++) {
            lats[i] = 19.563 + i * 0.0001;
            lons[i] = -96.918;
        }
        return new OsmDataFetcher.OsmElement(
                OsmDataFetcher.Kind.HIGHWAY, lats, lons, id, "way");
    }

    public static void main(String[] args) {
        List<OsmDataFetcher.OsmElement> base = new ArrayList<>();
        base.add(way(42, 3));   // recortada corta por el primer corredor
        base.add(way(7, 5));

        List<OsmDataFetcher.OsmElement> incoming = new ArrayList<>();
        incoming.add(way(42, 9));  // misma calle, geometría completa
        incoming.add(way(9, 2));

        List<OsmDataFetcher.OsmElement> merged =
                OsmAccumulator.merge(base, incoming, 100);
        check(merged.size() == 3, "sin duplicados");
        check(merged.get(0).id == 42 && merged.get(0).lats.length == 9,
                "gana la geometría más larga");
        check(merged.get(1).id == 7, "orden de llegada conservado");
        check(merged.get(2).id == 9, "nuevo al final");

        // La versión corta NO pisa a la larga ya acumulada.
        List<OsmDataFetcher.OsmElement> shortAgain = new ArrayList<>();
        shortAgain.add(way(42, 2));
        List<OsmDataFetcher.OsmElement> merged2 =
                OsmAccumulator.merge(merged, shortAgain, 100);
        check(merged2.get(0).lats.length == 9, "la corta no pisa a la larga");

        // Tope máximo sigue descartando los más antiguos.
        List<OsmDataFetcher.OsmElement> capped =
                OsmAccumulator.merge(base, incoming, 2);
        check(capped.size() == 2 && capped.get(0).id == 7,
                "tope conserva los recientes");

        System.out.println("OSM ACCUMULATOR: " + checks + " checks, "
                + failures + " failures");
        if (failures > 0) {
            System.exit(1);
        }
    }
}
