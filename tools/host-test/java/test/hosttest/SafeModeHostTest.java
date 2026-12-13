package hosttest;

import com.gpsquest96.gps.OsmDataFetcher.Kind;
import com.gpsquest96.gps.OsmDataFetcher.OsmElement;
import com.gpsquest96.gps.OsmDataFetcher.RoadClass;
import com.gpsquest96.route.Route;
import com.gpsquest96.route.RouteGenerator;
import com.gpsquest96.route.RouteNode;
import com.gpsquest96.route.SafeModeGuard;
import com.gpsquest96.route.SafeModeGuard.Transition;

import java.util.ArrayList;
import java.util.List;

/**
 * Host test de spec 019 slice 3 (Modo Seguro, M8/M9).
 * <p>
 * Sin Android, sin red y sin POCO: compila las clases reales
 * {@code com.gpsquest96.route.SafeModeGuard} y
 * {@code com.gpsquest96.route.RouteGenerator} contra stubs de Android.
 * <p>
 * Cubre (criterios 5 y 10 de la spec §6, verificables en host):
 *  1. Geometría (M8/M9): distancia a la vía mayor más cercana; el
 *     tramo que la cruza se detecta; el que no, no. Las vías no
 *     mayores (residential/service) nunca cuentan.
 *  2. Pausa en runtime (M9): pausa dentro del radio de seguridad,
 *     histéresis (no reanuda hasta alejarse más), reanuda al alejarse;
 *     sin datos no se inventa pausa.
 *  3. Colocación (M8): el generador no coloca un POI cuyo tramo desde
 *     el nodo anterior cruce una vía primaria, ni nodos dentro del
 *     radio de seguridad; el respaldo sintético tampoco.
 * <p>
 * No cubre (dispositivo): la pausa real en calle junto a una avenida
 * ni la reanudación al alejarse (criterio 10: sesión de calle).
 */
public class SafeModeHostTest {

    private static int checks = 0;

    // Escena sintética alrededor de (19.5, -96.9): una avenida primary
    // corre de este a oeste por lat 19.5 (lon -96.901 a -96.899); una
    // calle residential corre paralela 100 m al sur.
    private static final double BASE_LAT = 19.5;
    private static final double BASE_LON = -96.9;

    public static void main(String[] args) {
        geometry();
        runtimePause();
        crossingIntent();
        placement();
        System.out.println("SAFE MODE HOST TEST OK (" + checks + " comprobaciones)");
    }

    // ------------------------------------------------------------------
    // Escena
    // ------------------------------------------------------------------

    private static OsmElement majorAve() {
        return new OsmElement(Kind.HIGHWAY, RoadClass.PRIMARY,
                new double[] {BASE_LAT, BASE_LAT},
                new double[] {BASE_LON - 0.001, BASE_LON + 0.001}, 1L, "way");
    }

    private static OsmElement residentialSt() {
        double lat = BASE_LAT - 100.0 / 111320.0;
        return new OsmElement(Kind.HIGHWAY, RoadClass.RESIDENTIAL,
                new double[] {lat, lat},
                new double[] {BASE_LON - 0.001, BASE_LON + 0.001}, 2L, "way");
    }

    private static OsmElement poi(Kind kind, double lat, double lon, long id) {
        return new OsmElement(kind, RoadClass.NONE,
                new double[] {lat}, new double[] {lon}, id, "node");
    }

    /** Punto a {@code northM} metros al norte y {@code eastM} al este de la base. */
    private static double[] offset(double northM, double eastM) {
        double lat = BASE_LAT + northM / 111320.0;
        double lon = BASE_LON + eastM / (111320.0 * Math.cos(Math.toRadians(BASE_LAT)));
        return new double[] {lat, lon};
    }

    // ------------------------------------------------------------------
    // 1. Geometría
    // ------------------------------------------------------------------

    private static void geometry() {
        List<OsmElement> els = new ArrayList<OsmElement>();
        els.add(majorAve());
        els.add(residentialSt());

        double[] onAve = offset(0, 0);
        check("distancia sobre la avenida ≈ 0",
                SafeModeGuard.nearestMajorDistanceM(onAve[0], onAve[1], els) < 1.0);

        double[] near = offset(10, 0);
        check("10 m de la avenida: dentro del radio (≤15)",
                SafeModeGuard.isNearMajor(near[0], near[1], els));

        double[] far = offset(100, 0);
        check("100 m de la avenida: fuera del radio",
                !SafeModeGuard.isNearMajor(far[0], far[1], els));
        double dFar = SafeModeGuard.nearestMajorDistanceM(far[0], far[1], els);
        check("100 m de la avenida: distancia ≈ 100 (fue " + dFar + ")",
                Math.abs(dFar - 100.0) < 3.0);

        // La residential a 100 m al sur NO es vía mayor: un punto sobre
        // ella está a 100 m de la avenida, no a 0.
        double[] onRes = offset(-100, 0);
        check("sobre la residential: NO es vía mayor",
                !SafeModeGuard.isNearMajor(onRes[0], onRes[1], els));

        // Cruce norte→sur sobre la avenida: sí cruza.
        double[] n = offset(50, 0);
        double[] s = offset(-50, 0);
        check("tramo norte-sur cruza la avenida",
                SafeModeGuard.segmentCrossesMajor(n[0], n[1], s[0], s[1], els));

        // Tramo paralelo al sur de la avenida: no cruza.
        double[] a = offset(-50, -40);
        double[] b = offset(-50, 40);
        check("tramo paralelo al sur no cruza la avenida",
                !SafeModeGuard.segmentCrossesMajor(a[0], a[1], b[0], b[1], els));

        // Tramo que se queda al norte: no cruza.
        double[] c = offset(80, -40);
        double[] d = offset(80, 40);
        check("tramo paralelo al norte no cruza la avenida",
                !SafeModeGuard.segmentCrossesMajor(c[0], c[1], d[0], d[1], els));

        // Sin vías mayores: nada cerca, nada cruza.
        List<OsmElement> none = new ArrayList<OsmElement>();
        none.add(residentialSt());
        check("sin vías mayores: distancia infinita",
                Double.isInfinite(SafeModeGuard.nearestMajorDistanceM(
                        onAve[0], onAve[1], none)));
        check("sin vías mayores: ningún tramo cruza",
                !SafeModeGuard.segmentCrossesMajor(n[0], n[1], s[0], s[1], none));
        check("lista null: distancia infinita",
                Double.isInfinite(SafeModeGuard.nearestMajorDistanceM(
                        onAve[0], onAve[1], (List<OsmElement>) null)));
    }

    // ------------------------------------------------------------------
    // 2. Pausa en runtime (M9)
    // ------------------------------------------------------------------

    private static void runtimePause() {
        List<OsmElement> els = new ArrayList<OsmElement>();
        els.add(majorAve());
        els.add(residentialSt());

        SafeModeGuard guard = new SafeModeGuard();
        double[] far = offset(100, 0);
        check("lejos: sin pausa, sin transición",
                guard.update(far[0], far[1], els) == Transition.NONE && !guard.isPaused());

        double[] near = offset(10, 0);
        check("a 10 m: pausa (transición PAUSED)",
                guard.update(near[0], near[1], els) == Transition.PAUSED && guard.isPaused());

        check("sigue cerca: sin transición nueva",
                guard.update(near[0], near[1], els) == Transition.NONE && guard.isPaused());

        // Histéresis: a 20 m (>15 pero ≤25) sigue pausado.
        double[] mid = offset(20, 0);
        check("a 20 m: sigue pausado (histéresis, resume >25)",
                guard.update(mid[0], mid[1], els) == Transition.NONE && guard.isPaused());

        double[] away = offset(40, 0);
        check("a 40 m: reanuda (transición RESUMED)",
                guard.update(away[0], away[1], els) == Transition.RESUMED && !guard.isPaused());

        // Sin datos OSM no se inventa pausa.
        SafeModeGuard guard2 = new SafeModeGuard();
        check("sin datos: no pausa sobre la avenida",
                guard2.update(BASE_LAT, BASE_LON, new ArrayList<OsmElement>()) == Transition.NONE
                        && !guard2.isPaused());

        // Y si estaba pausado y se pierden los datos, reanuda.
        SafeModeGuard guard3 = new SafeModeGuard();
        guard3.update(near[0], near[1], els);
        check("pausado y sin datos: reanuda",
                guard3.update(near[0], near[1], new ArrayList<OsmElement>()) == Transition.RESUMED
                        && !guard3.isPaused());
    }

    // ------------------------------------------------------------------
    // 3. Colocación (M8)
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // 2b. Intención de cruce (encargo calle 12 dic): la banqueta no pausa
    // ------------------------------------------------------------------

    private static void crossingIntent() {
        List<OsmElement> els = new ArrayList<OsmElement>();
        els.add(majorAve());
        long now = 1000000L;

        // Banqueta: fixes avanzando en paralelo (rumbo este, 90) a 10 m
        // al norte del eje durante 200 m: nunca pausa.
        SafeModeGuard banqueta = new SafeModeGuard();
        boolean pausedEver = false;
        for (int east = -100; east <= 100; east += 20) {
            double[] pt = offset(10, east);
            Transition tr = banqueta.update(pt[0], pt[1], 90.0, 5.0, now, now, els);
            if (tr == Transition.PAUSED) pausedEver = true;
            now += 1000;
        }
        check("banqueta paralela a 10 m: nunca pausa", !pausedEver && !banqueta.isPaused());

        // Marcha hacia la avenida (rumbo sur, 180) desde 30 m: la
        // proyección de 20 m aún no cruza; desde 15 m sí cruza y pausa
        // antes de pisar el eje.
        SafeModeGuard hacia = new SafeModeGuard();
        double[] p30 = offset(30, 0);
        check("a 30 m rumbo a la avenida: sin pausa todavia",
                hacia.update(p30[0], p30[1], 180.0, 5.0, now, now, els) == Transition.NONE);
        double[] p15 = offset(15, 0);
        check("a 15 m rumbo a la avenida: pausa por intencion de cruce",
                hacia.update(p15[0], p15[1], 180.0, 5.0, now, now, els) == Transition.PAUSED);

        // Sobre la calzada (2 m del eje): pausa sea cual sea el rumbo.
        SafeModeGuard calzada = new SafeModeGuard();
        double[] p2 = offset(2, 0);
        check("a 2 m del eje: pausa con cualquier rumbo",
                calzada.update(p2[0], p2[1], 90.0, 5.0, now, now, els) == Transition.PAUSED);

        // Precisión mala (35 m) a 10 m del eje rumbo a cruzar: no pausa.
        SafeModeGuard impreciso = new SafeModeGuard();
        double[] p10 = offset(10, 0);
        check("fix impreciso (35 m) no inicia pausa",
                impreciso.update(p10[0], p10[1], 180.0, 35.0, now, now, els) == Transition.NONE
                        && !impreciso.isPaused());

        // Pausado y el fix se queda viejo (>15 s): reanuda solo.
        SafeModeGuard viejo = new SafeModeGuard();
        viejo.update(p2[0], p2[1], 90.0, 5.0, now, now, els);
        check("pausado sobre la calzada", viejo.isPaused());
        check("fix viejo libera la pausa (nunca latcheada)",
                viejo.update(p2[0], p2[1], 90.0, 5.0, now, now + 16000, els) == Transition.RESUMED
                        && !viejo.isPaused());

        // Reanudar: alejarse a 30 m sin proyección de cruce reanuda;
        // alejarse pero rumbo de vuelta a la avenida no.
        SafeModeGuard reanuda = new SafeModeGuard();
        reanuda.update(p15[0], p15[1], 180.0, 5.0, now, now, els);
        double[] p30n = offset(30, 0);
        check("a 30 m: reanuda (la proyeccion de 20 m no alcanza el eje)",
                reanuda.update(p30n[0], p30n[1], 180.0, 5.0, now, now, els) == Transition.RESUMED
                        && !reanuda.isPaused());
        check("al volver a 15 m rumbo a cruzar: pausa otra vez",
                reanuda.update(p15[0], p15[1], 180.0, 5.0, now, now, els) == Transition.PAUSED);

        // clearPause limpia sin evaluar.
        SafeModeGuard limpia = new SafeModeGuard();
        limpia.update(p2[0], p2[1], 90.0, 5.0, now, now, els);
        check("clearPause reanuda", limpia.clearPause() == Transition.RESUMED
                && !limpia.isPaused());
    }

    private static void placement() {
        // Ancla al sur de la avenida. Un POI (SHOP) al norte, cruzando
        // la avenida: el generador NO debe colocarlo. Un POI al sur,
        // del mismo lado: sí debe aparecer.
        List<OsmElement> els = new ArrayList<OsmElement>();
        els.add(majorAve());
        double[] southPoi = offset(-60, 30);
        double[] northPoi = offset(60, 30);
        els.add(poi(Kind.SHOP, southPoi[0], southPoi[1], 10L));
        els.add(poi(Kind.SHOP, northPoi[0], northPoi[1], 11L));
        double[] anchor = offset(-60, 0);

        Route route = RouteGenerator.generate("rom-v0", anchor[0], anchor[1], 10.0, 0L,
                els, 180);
        boolean hasSouth = false;
        boolean hasNorth = false;
        for (RouteNode node : route.nodes) {
            if (node.action == RouteNode.Action.USE) {
                if (Math.abs(node.lat - southPoi[0]) < 1e-9
                        && Math.abs(node.lon - southPoi[1]) < 1e-9) hasSouth = true;
                if (Math.abs(node.lat - northPoi[0]) < 1e-9
                        && Math.abs(node.lon - northPoi[1]) < 1e-9) hasNorth = true;
            }
        }
        check("M8: el POI del mismo lado SÍ se coloca", hasSouth);
        check("M8: el POI cruzando la avenida NO se coloca", !hasNorth);

        // Ningún tramo consecutivo cruza la avenida y ningún nodo cae
        // dentro del radio de seguridad de una vía mayor.
        List<double[]> segs = SafeModeGuard.collectMajorSegments(els);
        boolean anyCross = false;
        boolean anyNear = false;
        RouteNode prev = null;
        for (RouteNode node : route.nodes) {
            if (SafeModeGuard.nearestSegmentDistanceM(node.lat, node.lon, segs)
                    <= SafeModeGuard.SAFE_RADIUS_M) {
                anyNear = true;
            }
            if (prev != null && SafeModeGuard.segmentCrossesAny(
                    prev.lat, prev.lon, node.lat, node.lon, segs)) {
                anyCross = true;
            }
            prev = node;
        }
        check("M8: ningún tramo consecutivo cruza la avenida", !anyCross);
        check("M8: ningún nodo dentro del radio de la avenida", !anyNear);
    }

    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) {
            throw new AssertionError("FALLO: " + name);
        }
    }
}
