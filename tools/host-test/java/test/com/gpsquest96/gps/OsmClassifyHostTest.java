package com.gpsquest96.gps;

import org.json.JSONObject;

import java.util.List;

/**
 * Host test de spec 004 slice 1 — clasificación OSM POI-first.
 * <p>
 * Compila la clase REAL `OsmDataFetcher` contra stubs de Android y el `org.json` de la
 * caché de Gradle. Sin emulador, sin red y sin POCO.
 * <p>
 * Lo que se prueba:
 *  1. Un hospital (`building=yes` + `amenity=hospital`) sale AMENITY, no BUILDING.
 *  2. Un monumento (`historic=monument`) sale TOURISM.
 *  3. Un POI nunca queda tapado por un tag de terreno (shop, highway, building).
 *  4. Cada valor del enum es alcanzable y el enum tiene exactamente 8 valores.
 *  5. `parse()` conserva nodos y vías, y descarta lo que no tiene tipo.
 */
public class OsmClassifyHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        hospitalIsAmenity();
        monumentIsTourism();
        poiBeatsTerrain();
        terrainFallbacks();
        enumIsMinimalAndComplete();
        parseKeepsNodesAndWays();
        roadClassFromHighwayTag();
        parseCarriesRoadClass();
        clipGeometry();
        corridorCoversDiagonals();
        System.out.println("OSM CLASSIFY HOST TEST OK (" + checks + " comprobaciones)");
    }

    /** Criterio 2: hospital con building=yes + amenity=hospital → AMENITY. */
    private static void hospitalIsAmenity() {
        check("hospital → AMENITY", kind("{\"building\":\"yes\",\"amenity\":\"hospital\"}")
                == OsmDataFetcher.Kind.AMENITY);
        check("farmacia (nodo) → AMENITY", kind("{\"amenity\":\"pharmacy\"}")
                == OsmDataFetcher.Kind.AMENITY);
        check("escuela con building → AMENITY", kind("{\"building\":\"school\",\"amenity\":\"school\"}")
                == OsmDataFetcher.Kind.AMENITY);
    }

    /** Criterio 3: monumento (historic=monument) → TOURISM. */
    private static void monumentIsTourism() {
        check("monumento → TOURISM", kind("{\"historic\":\"monument\"}")
                == OsmDataFetcher.Kind.TOURISM);
        check("museo con building → TOURISM", kind("{\"tourism\":\"museum\",\"building\":\"yes\"}")
                == OsmDataFetcher.Kind.TOURISM);
        check("hotel con building → TOURISM", kind("{\"tourism\":\"hotel\",\"building\":\"hotel\"}")
                == OsmDataFetcher.Kind.TOURISM);
    }

    /** Un POI no queda tapado por terreno genérico. */
    private static void poiBeatsTerrain() {
        check("tienda en edificio → SHOP", kind("{\"shop\":\"convenience\",\"building\":\"yes\"}")
                == OsmDataFetcher.Kind.SHOP);
        check("amenity sobre highway → AMENITY",
                kind("{\"amenity\":\"fuel\",\"highway\":\"services\"}") == OsmDataFetcher.Kind.AMENITY);
        check("historic sobre park → TOURISM",
                kind("{\"historic\":\"ruins\",\"leisure\":\"park\"}") == OsmDataFetcher.Kind.TOURISM);
    }

    /** El terreno sigue clasificando como antes. */
    private static void terrainFallbacks() {
        check("edificio solo → BUILDING", kind("{\"building\":\"yes\"}") == OsmDataFetcher.Kind.BUILDING);
        check("calle → HIGHWAY", kind("{\"highway\":\"residential\"}") == OsmDataFetcher.Kind.HIGHWAY);
        check("parque → PARK", kind("{\"leisure\":\"park\"}") == OsmDataFetcher.Kind.PARK);
        check("agua → WATER", kind("{\"natural\":\"water\"}") == OsmDataFetcher.Kind.WATER);
        check("bosque → WOOD", kind("{\"natural\":\"wood\"}") == OsmDataFetcher.Kind.WOOD);
        check("sin tags conocidos → null", kind("{\"name\":\"x\"}") == null);
        check("vacío → null", kind("{}") == null);
    }

    /** Criterio 4: cero valores muertos; el enum se queda en 8. */
    private static void enumIsMinimalAndComplete() {
        check("enum con 8 valores", OsmDataFetcher.Kind.values().length == 8);
        check("HIGHWAY alcanzable", kind("{\"highway\":\"path\"}") == OsmDataFetcher.Kind.HIGHWAY);
        check("PARK alcanzable", kind("{\"leisure\":\"park\"}") == OsmDataFetcher.Kind.PARK);
        check("WOOD alcanzable", kind("{\"natural\":\"wood\"}") == OsmDataFetcher.Kind.WOOD);
        check("BUILDING alcanzable", kind("{\"building\":\"yes\"}") == OsmDataFetcher.Kind.BUILDING);
        check("WATER alcanzable", kind("{\"natural\":\"water\"}") == OsmDataFetcher.Kind.WATER);
        check("SHOP alcanzable", kind("{\"shop\":\"bakery\"}") == OsmDataFetcher.Kind.SHOP);
        check("TOURISM alcanzable", kind("{\"tourism\":\"attraction\"}") == OsmDataFetcher.Kind.TOURISM);
        check("AMENITY alcanzable", kind("{\"amenity\":\"townhall\"}") == OsmDataFetcher.Kind.AMENITY);
    }

    /** Criterio 1 por el camino real: `parse()` acepta nodos y vías. */
    private static void parseKeepsNodesAndWays() {
        String json = "{\"elements\":["
                + "{\"type\":\"node\",\"lat\":19.5,\"lon\":-96.9,"
                + "\"tags\":{\"amenity\":\"pharmacy\"}},"
                + "{\"type\":\"way\",\"tags\":{\"building\":\"yes\",\"amenity\":\"hospital\"},"
                + "\"geometry\":[{\"lat\":19.5,\"lon\":-96.9},{\"lat\":19.5001,\"lon\":-96.9}]},"
                + "{\"type\":\"way\",\"tags\":{\"highway\":\"residential\"},"
                + "\"geometry\":[{\"lat\":19.5,\"lon\":-96.9},{\"lat\":19.5002,\"lon\":-96.9}]},"
                + "{\"type\":\"node\",\"lat\":19.5,\"lon\":-96.9,\"tags\":{\"name\":\"sin tipo\"}}"
                + "]}";
        List<OsmDataFetcher.OsmElement> parsed = OsmDataFetcher.parse(json);
        check("parse conserva 3 de 4 elementos (descarta el sin tipo)", parsed.size() == 3);
        check("nodo farmacia → AMENITY", parsed.get(0).kind == OsmDataFetcher.Kind.AMENITY);
        check("vía hospital → AMENITY", parsed.get(1).kind == OsmDataFetcher.Kind.AMENITY);
        check("vía calle → HIGHWAY", parsed.get(2).kind == OsmDataFetcher.Kind.HIGHWAY);
        check("nodo con geometría de 1 punto", parsed.get(0).lats.length == 1);
        check("vía con geometría de 2 puntos", parsed.get(1).lats.length == 2);
    }

    /** 2026-12-03 (019): jerarquía vial para el Modo Seguro, sin tocar Kind. */
    private static void roadClassFromHighwayTag() {
        check("primary → PRIMARY", OsmDataFetcher.RoadClass.fromHighwayTag("primary")
                == OsmDataFetcher.RoadClass.PRIMARY);
        check("secondary → SECONDARY", OsmDataFetcher.RoadClass.fromHighwayTag("secondary")
                == OsmDataFetcher.RoadClass.SECONDARY);
        check("trunk → TRUNK", OsmDataFetcher.RoadClass.fromHighwayTag("trunk")
                == OsmDataFetcher.RoadClass.TRUNK);
        check("trunk_link → TRUNK", OsmDataFetcher.RoadClass.fromHighwayTag("trunk_link")
                == OsmDataFetcher.RoadClass.TRUNK);
        check("motorway → MOTORWAY", OsmDataFetcher.RoadClass.fromHighwayTag("motorway")
                == OsmDataFetcher.RoadClass.MOTORWAY);
        check("Primary (mayúsculas) → PRIMARY", OsmDataFetcher.RoadClass.fromHighwayTag(" Primary ")
                == OsmDataFetcher.RoadClass.PRIMARY);
        check("primary es mayor", OsmDataFetcher.RoadClass.PRIMARY.isMajor());
        check("secondary es mayor", OsmDataFetcher.RoadClass.SECONDARY.isMajor());
        check("trunk es mayor", OsmDataFetcher.RoadClass.TRUNK.isMajor());
        check("motorway es mayor", OsmDataFetcher.RoadClass.MOTORWAY.isMajor());
        check("residential no es mayor", !OsmDataFetcher.RoadClass.RESIDENTIAL.isMajor());
        check("living_street → RESIDENTIAL", OsmDataFetcher.RoadClass.fromHighwayTag("living_street")
                == OsmDataFetcher.RoadClass.RESIDENTIAL);
        check("service → SERVICE", OsmDataFetcher.RoadClass.fromHighwayTag("service")
                == OsmDataFetcher.RoadClass.SERVICE);
        check("footway → OTHER y no mayor", OsmDataFetcher.RoadClass.fromHighwayTag("footway")
                == OsmDataFetcher.RoadClass.OTHER
                && !OsmDataFetcher.RoadClass.OTHER.isMajor());
        check("vacío → NONE", OsmDataFetcher.RoadClass.fromHighwayTag("")
                == OsmDataFetcher.RoadClass.NONE);
        check("null → NONE", OsmDataFetcher.RoadClass.fromHighwayTag(null)
                == OsmDataFetcher.RoadClass.NONE);
    }

    /** El parser real conserva la clase vial y Kind sigue siendo HIGHWAY. */
    private static void parseCarriesRoadClass() {
        String json = "{\"elements\":["
                + wayJson(1, "primary") + ","
                + wayJson(2, "secondary") + ","
                + wayJson(3, "trunk") + ","
                + wayJson(4, "residential") + ","
                + wayJson(5, "footway") + ","
                + "{\"type\":\"way\",\"id\":6,\"tags\":{\"leisure\":\"park\"},"
                + "\"geometry\":[{\"lat\":19.5,\"lon\":-96.9},"
                + "{\"lat\":19.5001,\"lon\":-96.9}]}"
                + "]}";
        List<OsmDataFetcher.OsmElement> parsed = OsmDataFetcher.parse(json);
        check("parse: primary → PRIMARY", parsed.get(0).roadClass
                == OsmDataFetcher.RoadClass.PRIMARY);
        check("parse: secondary → SECONDARY", parsed.get(1).roadClass
                == OsmDataFetcher.RoadClass.SECONDARY);
        check("parse: trunk → TRUNK", parsed.get(2).roadClass
                == OsmDataFetcher.RoadClass.TRUNK);
        check("parse: residential → RESIDENTIAL", parsed.get(3).roadClass
                == OsmDataFetcher.RoadClass.RESIDENTIAL);
        check("parse: footway → OTHER", parsed.get(4).roadClass
                == OsmDataFetcher.RoadClass.OTHER);
        check("parse: Kind sigue HIGHWAY", parsed.get(0).kind
                == OsmDataFetcher.Kind.HIGHWAY);
        check("parse: vía mayor detectada", parsed.get(0).roadClass.isMajor());
        check("parse: parque sin clase vial", parsed.get(5).roadClass
                == OsmDataFetcher.RoadClass.NONE);
    }

    private static String wayJson(long id, String highway) {
        return "{\"type\":\"way\",\"id\":" + id + ",\"tags\":{\"highway\":\"" + highway + "\"},"
                + "\"geometry\":[{\"lat\":19.5,\"lon\":-96.9},"
                + "{\"lat\":19.5001,\"lon\":-96.9}]}";
    }

    /**
     * Criterio 2026-11-08: una vía que solo cruza el círculo no debe entrar
     * completa. Se conservan únicamente los puntos dentro de la unión de círculos.
     */
    private static void clipGeometry() {
        String json = "{\"elements\":["
                + "{\"type\":\"node\",\"id\":1,\"lat\":19.5,\"lon\":-96.9,"
                + "\"tags\":{\"amenity\":\"pharmacy\"}},"
                + "{\"type\":\"node\",\"id\":2,\"lat\":19.6,\"lon\":-96.9,"
                + "\"tags\":{\"amenity\":\"pharmacy\"}},"
                + "{\"type\":\"way\",\"id\":10,\"tags\":{\"highway\":\"residential\"},"
                + "\"geometry\":[{\"lat\":19.5,\"lon\":-96.9},"
                + "{\"lat\":19.5001,\"lon\":-96.9},{\"lat\":19.51,\"lon\":-96.9},"
                + "{\"lat\":19.5002,\"lon\":-96.9}]},"
                + "{\"type\":\"way\",\"id\":11,\"tags\":{\"highway\":\"residential\"},"
                + "\"geometry\":[{\"lat\":19.5,\"lon\":-96.9},{\"lat\":19.6,\"lon\":-96.9}]},"
                + "{\"type\":\"node\",\"id\":3,\"lat\":19.503,\"lon\":-96.9,"
                + "\"tags\":{\"amenity\":\"pharmacy\"}}"
                + "]}";
        List<OsmDataFetcher.OsmElement> clipped = OsmDataFetcher.parse(json,
                new double[][] {{19.5, -96.9}}, 150.0);
        check("recorte: nodo dentro se conserva", clipped.size() == 2);
        check("recorte: nodo a 11 km se descarta", clipped.get(0).id == 1);
        check("recorte: vía queda con 3 puntos", clipped.get(1).id == 10
                && clipped.get(1).lats.length == 3);
        List<OsmDataFetcher.OsmElement> union = OsmDataFetcher.parse(json,
                new double[][] {{19.5, -96.9}, {19.503, -96.9}}, 150.0);
        check("recorte: unión conserva el segundo centro",
                union.size() == 3 && union.get(2).id == 3);
        check("sin centros no recorta", OsmDataFetcher.parse(json).size() == 5);
    }

    /**
     * Follow-up 2026-11-09 (spec 004 slice 2): el corredor cubre tambien las
     * diagonales. Antes: 5 centros (ancla + 4 cardinales), alcance ~208 m en
     * diagonal y ~270 m en los ejes. Ahora: 9 centros (ancla + 4 cardinales +
     * 4 diagonales a spanM), alcance ~270 m tambien en diagonal.
     */
    private static void corridorCoversDiagonals() {
        double lat = 19.5, lon = -96.9, radiusM = 150.0, spanM = 120.0;
        String q = OsmDataFetcher.buildCorridorQuery(lat, lon, radiusM, spanM);
        java.util.Set<String> centers = new java.util.HashSet<String>();
        int aroundCount = 0;
        int idx = 0;
        while ((idx = q.indexOf("(around:150,", idx)) >= 0) {
            aroundCount++;
            int end = q.indexOf(')', idx);
            centers.add(q.substring(idx, end + 1));
            idx = end + 1;
        }
        check("corredor: 9 centros x 12 clausulas = 108 around", aroundCount == 108);
        check("corredor: 9 centros distintos", centers.size() == 9);
        // Geometria: 1 centro + 8 satelites a spanM en los 8 rumbos.
        boolean[] bearingSeen = new boolean[8];
        double diagReach = 0.0;
        for (String c : centers) {
            // c es "(around:150,lat,lon)": extraer lat/lon.
            String inner = c.substring("(around:150,".length(), c.length() - 1);
            String[] parts = inner.split(",");
            double clat = Double.parseDouble(parts[0]);
            double clon = Double.parseDouble(parts[1]);
            double d = haversineM(lat, lon, clat, clon);
            if (d < 1.0) continue;
            check("corredor: satelite a spanM (" + Math.round(d) + " m)",
                    Math.abs(d - spanM) < 2.0);
            double br = bearingDeg(lat, lon, clat, clon);
            int slot = (int) Math.round(br / 45.0) % 8;
            bearingSeen[slot] = true;
            if (slot % 2 == 1) diagReach = Math.max(diagReach, d + radiusM);
        }
        for (int i = 0; i < 8; i++) {
            check("corredor: rumbo " + (i * 45) + " cubierto", bearingSeen[i]);
        }
        check("corredor: alcance diagonal >= 265 m (" + Math.round(diagReach) + " m)",
                diagReach >= 265.0);
    }

    private static double haversineM(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.sqrt(a));
    }

    private static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.cos(dLon);
        double br = Math.toDegrees(Math.atan2(y, x));
        return (br + 360.0) % 360.0;
    }

    private static OsmDataFetcher.Kind kind(String tagsJson) {
        try {
            return OsmDataFetcher.classify(new JSONObject(tagsJson));
        } catch (Exception e) {
            throw new RuntimeException("JSON de prueba inválido: " + tagsJson, e);
        }
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
