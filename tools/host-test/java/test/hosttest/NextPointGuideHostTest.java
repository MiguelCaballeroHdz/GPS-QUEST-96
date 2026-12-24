package hosttest;

import com.gpsquest96.route.NextPointGuide;
import com.gpsquest96.route.Route;
import com.gpsquest96.route.RouteFormatException;
import com.gpsquest96.route.RouteNode;
import com.gpsquest96.route.RouteProgress;

import java.util.ArrayList;
import java.util.List;

/**
 * Host test de la spec 022 (punto siguiente resaltado).
 *
 * Cubre los criterios host de la spec: la distancia baja al caminar
 * hacia el punto por cualquier calle (es distancia recta al nodo, no
 * depende de la ruta tomada), entrar a la geovalla avanza al
 * siguiente sin reiniciar, sin fix fresco la distancia es «—» y nada
 * avanza, y el índice sobrevive en el JSON del progreso (con
 * compatibilidad hacia atrás: un progreso sin campo `guia` arranca
 * la guía en `posicion`). Mas la sincronía con `posicion` de la
 * spec 004: el avance con consumo sube la guía y el re-enganche la
 * baja, sin que la guía resuelva nodos jamás.
 */
public class NextPointGuideHostTest {

    private static int checks = 0;

    private static void check(boolean cond, String what) {
        checks++;
        if (!cond) throw new AssertionError("FALLO: " + what);
    }

    // Xalapa centro; 0.001° de latitud ≈ 111,3 m.
    private static final double LAT = 19.5275;
    private static final double LON = -96.9242;
    private static final double M_PER_0001_LAT = 111.32;

    private static Route route3() {
        List<RouteNode> nodes = new ArrayList<RouteNode>();
        nodes.add(RouteNode.at(0, RouteNode.Action.WALK, "walk",
                LAT + 0.002, LON, 15.0)); // ~223 m al norte
        nodes.add(RouteNode.at(1, RouteNode.Action.WALK, "walk",
                LAT + 0.004, LON, 15.0)); // ~445 m al norte
        nodes.add(RouteNode.at(2, RouteNode.Action.WALK, "walk",
                LAT + 0.006, LON, 15.0)); // ~668 m al norte
        return new Route("test-022", LAT, LON, 10.0, 1L, nodes);
    }

    public static void main(String[] args) throws Exception {
        distanceDecreases();
        geofenceAdvance();
        unreliableDoesNotAdvance();
        chainAdvance();
        syncWithProgress();
        freshness();
        labels();
        persistence();
        System.out.println("NEXT POINT GUIDE HOST TEST OK ("
                + checks + " comprobaciones)");
    }

    /** La distancia baja al acercarse, venga por la calle que venga. */
    private static void distanceDecreases() {
        NextPointGuide g = new NextPointGuide(route3(), 0);
        double far = g.distanceToNextM(LAT, LON);
        check(Math.abs(far - 2 * M_PER_0001_LAT) < 3.0,
                "distancia inicial ≈223 m: " + far);
        // Acercarse en diagonal (otra calle): la distancia recta baja igual.
        double mid = g.distanceToNextM(LAT + 0.001, LON + 0.001);
        check(mid < far, "en diagonal la distancia baja: " + mid + " < " + far);
        NextPointGuide.Result r = g.onPlayerPosition(LAT + 0.001, LON, true);
        check(!r.advanced, "a 111 m no hay llegada");
        check(Math.abs(r.distanceM - M_PER_0001_LAT) < 3.0,
                "distancia tras avanzar ≈111 m: " + r.distanceM);
        check(g.guideIndex() == 0, "la guía sigue en el nodo 0");
    }

    /** Entrar al radio efectivo (30 m) salta al siguiente punto. */
    private static void geofenceAdvance() {
        NextPointGuide g = new NextPointGuide(route3(), 0);
        // 25 m al sur del nodo 0: dentro del radio efectivo (30 m)
        // aunque el radio del nodo sea 15 m.
        double insideLat = LAT + 0.002 - 25.0 / 111320.0;
        NextPointGuide.Result r = g.onPlayerPosition(insideLat, LON, true);
        check(r.advanced, "a 25 m la geovalla avanza");
        check(r.fromIndex == 0 && r.toIndex == 1, "salta 0→1");
        check(g.nextNode().index == 1, "el resaltado es el nodo 1");
        check(r.distanceM > 150.0, "la distancia ya es al nodo 1: " + r.distanceM);
        // 35 m al sur del nodo 1: fuera del radio efectivo, no avanza.
        double outsideLat = LAT + 0.004 - 35.0 / 111320.0;
        r = g.onPlayerPosition(outsideLat, LON, true);
        check(!r.advanced && g.guideIndex() == 1, "a 35 m no avanza");
        // Radio efectivo: mínimo 30 m; un nodo con radio mayor lo conserva.
        check(NextPointGuide.effectiveRadiusM(
                RouteNode.at(0, RouteNode.Action.WALK, "walk", LAT, LON, 15.0))
                == NextPointGuide.MIN_GUIDE_RADIUS_M,
                "radio 15 → efectivo 30");
        check(NextPointGuide.effectiveRadiusM(
                RouteNode.at(0, RouteNode.Action.WALK, "walk", LAT, LON, 50.0))
                == 50.0, "radio 50 se conserva");
    }

    /** Sin fix fiable no hay avance ni número: nada se congela. */
    private static void unreliableDoesNotAdvance() {
        NextPointGuide g = new NextPointGuide(route3(), 0);
        NextPointGuide.Result r = g.onPlayerPosition(LAT + 0.002, LON, false);
        check(!r.advanced && g.guideIndex() == 0,
                "sobre el nodo pero sin fix fiable: no avanza");
        check(Double.isNaN(r.distanceM), "sin fix fiable la distancia es NaN");
        RouteNode node = g.nextNode();
        check(!NextPointGuide.isReliableForArrival(Float.NaN, node),
                "precisión desconocida no es fiable");
        check(!NextPointGuide.isReliableForArrival(45f, node),
                "precisión 45 m > radio 30 no es fiable");
        check(NextPointGuide.isReliableForArrival(10f, node),
                "precisión 10 m es fiable");
        check(!NextPointGuide.isReliableForArrival(0f, node),
                "precisión 0 (sin hasAccuracy) no es fiable");
        check(!NextPointGuide.isReliableForArrival(-3f, node),
                "precisión negativa no es fiable");
    }

    /** Nodos pegados: una posición dentro de dos radios avanza en cadena. */
    private static void chainAdvance() {
        List<RouteNode> nodes = new ArrayList<RouteNode>();
        nodes.add(RouteNode.at(0, RouteNode.Action.WALK, "walk", LAT, LON, 15.0));
        nodes.add(RouteNode.at(1, RouteNode.Action.WALK, "walk",
                LAT + 20.0 / 111320.0, LON, 15.0)); // 20 m al norte
        nodes.add(RouteNode.at(2, RouteNode.Action.WALK, "walk",
                LAT + 0.005, LON, 15.0));
        NextPointGuide g = new NextPointGuide(
                new Route("test-022", LAT, LON, 10.0, 1L, nodes), 0);
        NextPointGuide.Result r = g.onPlayerPosition(LAT, LON, true);
        check(r.advanced && r.toIndex == 2,
                "cadena 0→2 desde la misma posición: " + r.formatLog());
        check(!r.finished, "aún queda el nodo 2");
        // Llegar al último: fin de ruta, sin marcador ni distancia.
        r = g.onPlayerPosition(LAT + 0.005, LON, true);
        check(r.finished && g.isFinished() && g.nextNode() == null,
                "al entrar al último radio la guía termina");
        check(Double.isNaN(r.distanceM), "terminada: distancia NaN");
        check(Double.isNaN(g.distanceToNextM(LAT, LON)),
                "terminada: distanceToNextM NaN");
        r = g.onPlayerPosition(LAT, LON, true);
        check(!r.advanced, "terminada: ya no avanza");
    }

    /** Sincronía con `posicion` (004): avance sube, re-enganche baja. */
    private static void syncWithProgress() {
        NextPointGuide g = new NextPointGuide(route3(), 0);
        g.onPlayerPosition(LAT + 0.002, LON, true); // guía → 1 por geovalla
        check(g.guideIndex() == 1, "guía en 1 por geovalla");
        check(!g.syncWithProgress(0, false),
                "posicion 0 sin re-enganche no baja la guía (avatar atascado)");
        check(g.guideIndex() == 1, "la guía se queda en 1");
        check(g.syncWithProgress(0, true),
                "re-enganche a 0 baja la guía");
        check(g.guideIndex() == 0, "la guía volvió al pendiente 0");
        check(g.syncWithProgress(2, false),
                "posicion 2 (avance con consumo) sube la guía");
        check(g.guideIndex() == 2, "la guía no resalta nodos superados");
        check(!g.syncWithProgress(2, false), "sin cambio no reporta cambio");
        // Índices fuera de rango se recortan.
        NextPointGuide g2 = new NextPointGuide(route3(), 99);
        check(g2.guideIndex() == 3 && g2.isFinished(), "índice 99 → fin");
        NextPointGuide g3 = new NextPointGuide(route3(), -5);
        check(g3.guideIndex() == 0, "índice -5 → 0");
    }

    /** Frescura del fix: ≤10 s fresco; viejo o muy futuro no. */
    private static void freshness() {
        long now = 1000000L;
        check(NextPointGuide.isFresh(now, now), "fix de ahora: fresco");
        check(NextPointGuide.isFresh(now - 9999, now), "9,9 s: fresco");
        check(!NextPointGuide.isFresh(now - 10001, now), "10,1 s: viejo");
        check(NextPointGuide.isFresh(now + 2000, now),
                "2 s en el futuro (deriva): fresco");
        check(!NextPointGuide.isFresh(now + 60000, now),
                "60 s en el futuro: no fresco");
    }

    /** Etiquetas del HUD. */
    private static void labels() {
        check("Meta: —".equals(NextPointGuide.distanceLabel(false, Double.NaN)),
                "sin distancia: —");
        check("Meta: 0 m".equals(NextPointGuide.distanceLabel(false, 0.0)),
                "0 m");
        check("Meta: 223 m".equals(NextPointGuide.distanceLabel(false, 223.4)),
                "metros redondeados");
        check("Meta: 1.2 km".equals(NextPointGuide.distanceLabel(false, 1234.0)),
                "kilómetros con un decimal");
        check("Meta: ruta completa".equals(
                NextPointGuide.distanceLabel(true, Double.NaN)),
                "ruta completa");
        check("Meta: —".equals(NextPointGuide.distanceLabel(false, -5.0)),
                "distancia negativa: —");
        // Diagnóstico de llegada bloqueada por precisión (gate calle):
        // dentro del radio (30 m) con fix impreciso, la etiqueta lo dice.
        RouteNode node = route3().nodes.get(0);
        check(NextPointGuide.arrivalBlockedByAccuracy(8.0, 45f, node),
                "8 m con ±45 m: llegada bloqueada por precisión");
        check(!NextPointGuide.arrivalBlockedByAccuracy(8.0, 10f, node),
                "8 m con ±10 m: llegada fiable, sin bloqueo");
        check(!NextPointGuide.arrivalBlockedByAccuracy(80.0, 45f, node),
                "80 m: aún no llega, no es bloqueo");
        check(NextPointGuide.arrivalBlockedByAccuracy(8.0, Float.NaN, node),
                "8 m sin precisión conocida: bloqueada");
        check(!NextPointGuide.arrivalBlockedByAccuracy(Double.NaN, 45f, node),
                "sin distancia no hay bloqueo que diagnosticar");
        check("Meta: 8 m \u00b7 espera GPS \u00b145 m".equals(
                NextPointGuide.distanceLabel(false, 8.0, 45f, node)),
                "etiqueta bloqueada con precisión");
        check("Meta: 8 m \u00b7 espera GPS".equals(
                NextPointGuide.distanceLabel(false, 8.0, Float.NaN, node)),
                "etiqueta bloqueada sin precisión conocida");
        check("Meta: 80 m".equals(
                NextPointGuide.distanceLabel(false, 80.0, 45f, node)),
                "fuera del radio la etiqueta no lleva aviso");
        check("Meta: 8 m".equals(
                NextPointGuide.distanceLabel(false, 8.0, 10f, node)),
                "con fix fiable la etiqueta no lleva aviso");
    }

    /** El índice sobrevive en el JSON; el JSON viejo arranca en posicion. */
    private static void persistence() throws Exception {
        Route route = route3();
        RouteProgress p = new RouteProgress(route);
        check(p.getGuideIndex() == 0, "progreso nuevo: guia 0");
        p.setGuideIndex(2);
        String json = p.toJson();
        check(json.contains("\"guia\":2"), "el JSON lleva guia: " + json);
        RouteProgress back = RouteProgress.fromJson(json, route);
        check(back.getGuideIndex() == 2, "guia sobrevive el viaje: 2");
        // JSON anterior a la spec 022 (sin campo guia): guia = posicion.
        String old = "{\"schema_version\":1,\"rom_key\":\"test-022\","
                + "\"posicion\":1,\"resolved\":[0],\"skipped\":[],"
                + "\"updated_at\":7}";
        RouteProgress oldBack = RouteProgress.fromJson(old, route);
        check(oldBack.getGuideIndex() == 1,
                "sin campo guia, la guía arranca en posicion (1)");
        check(oldBack.getPosition() == 1 && oldBack.isResolved(0),
                "el progreso viejo carga igual que antes");
        // Guia fuera de rango: rechazo con motivo, no aplicación a medias.
        String bad = json.replace("\"guia\":2", "\"guia\":99");
        boolean rejected = false;
        try {
            RouteProgress.fromJson(bad, route);
        } catch (RouteFormatException e) {
            rejected = e.getMessage().contains("guia");
        }
        check(rejected, "guia 99 se rechaza con motivo");
        // setGuideIndex recorta.
        p.setGuideIndex(99);
        check(p.getGuideIndex() == 3, "setGuideIndex(99) → 3 (N)");
        p.setGuideIndex(-1);
        check(p.getGuideIndex() == 0, "setGuideIndex(-1) → 0");
    }
}
