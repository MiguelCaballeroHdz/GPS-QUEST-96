package com.gpsquest96.gps;

import java.util.List;

/**
 * Host test del blindaje del cuerpo Overpass (fix mapa en blanco, dic 2026).
 * <p>
 * Compila la clase REAL `OsmDataFetcher` contra stubs de Android y el
 * `org.json` vendoreado. Sin emulador, sin red y sin POCO.
 * <p>
 * Contexto: el espejo `overpass.kumi.systems` respondió HTTP 200 con una
 * página HTML de error (`OSM3S Response ... runtime error`). La app la aceptaba
 * como datos, la cacheaba, `parse()` devolvía cero elementos y se publicaba una
 * escena vacía: el mapa se quedaba en pergamino. Estas comprobaciones fijan:
 * <ol>
 *   <li>Una página de error (con o sin saltos de línea) NO es JSON válido.</li>
 *   <li>Un JSON de Overpass (con `"elements"`, aunque esté vacío) SÍ lo es.</li>
 *   <li>El BOM y los espacios iniciales no rompen la detección.</li>
 *   <li>`parse()` de una página de error devuelve lista vacía sin lanzar.</li>
 * </ol>
 */
public class OsmBodyHostTest {

    private static int checks = 0;

    /** Respuesta real del espejo roto (634 B con saltos de línea). */
    private static final String KUMI_ERROR =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\"\n"
            + "    \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n"
            + "<html xmlns=\"http://www.w3.org/1999/xhtml\" xml:lang=\"en\" lang=\"en\">\n"
            + "<head>\n"
            + "  <meta http-equiv=\"content-type\" content=\"text/html; charset=utf-8\" lang=\"en\"/>\n"
            + "  <title>OSM3S Response</title>\n"
            + "</head>\n"
            + "<body>\n"
            + "\n"
            + "<p>The data included in this document is from www.openstreetmap.org. "
            + "The data is made available under ODbL.</p>\n"
            + "<p><strong style=\"color:#FF0000\">Error</strong>: runtime error: "
            + "open64: 2 No such file or directory /opt/osm/db//osm3s_osm_base "
            + "Unix_Socket::7 </p>\n"
            + "\n"
            + "</body>\n"
            + "</html>\n";

    /** Mismo error tal como lo guarda la app: `readLine()` + `append` sin `\n`. */
    private static final String KUMI_ERROR_ONE_LINE = KUMI_ERROR.replace("\n", "");

    public static void main(String[] args) {
        errorPageIsRejected();
        validJsonIsAccepted();
        whitespaceAndBom();
        malformedIsRejected();
        parseOfErrorIsEmpty();
        System.out.println("OSM BODY HOST TEST OK (" + checks + " comprobaciones)");
    }

    /** El fallo del vídeo: el espejo devuelve 200 + HTML; debe rechazarse. */
    private static void errorPageIsRejected() {
        check("página de error (con \\n) no es JSON", !OsmDataFetcher.isOverpassJson(KUMI_ERROR));
        check("página de error (una línea, 619 B) no es JSON",
                !OsmDataFetcher.isOverpassJson(KUMI_ERROR_ONE_LINE));
        check("error con espacios iniciales no es JSON",
                !OsmDataFetcher.isOverpassJson("  \n\t" + KUMI_ERROR_ONE_LINE));
    }

    /** Un cuerpo real de Overpass es aceptado, incluso si la zona no tiene datos. */
    private static void validJsonIsAccepted() {
        check("elements vacío es JSON válido",
                OsmDataFetcher.isOverpassJson("{\"version\":0.6,\"elements\":[]}"));
        check("elements con una vía es JSON válido",
                OsmDataFetcher.isOverpassJson("{\"elements\":[{\"type\":\"way\",\"id\":1}]}"));
        check("JSON con espacios es válido",
                OsmDataFetcher.isOverpassJson("  {\n  \"elements\": []\n}  "));
    }

    /** BOM y espacios iniciales no deben romper la detección de `{`. */
    private static void whitespaceAndBom() {
        check("BOM + JSON válido",
                OsmDataFetcher.isOverpassJson("\uFEFF{\"elements\":[]}"));
        check("solo espacios no es JSON", !OsmDataFetcher.isOverpassJson("   \n\t  "));
    }

    /** Cuerpos claramente inválidos. */
    private static void malformedIsRejected() {
        check("null no es JSON", !OsmDataFetcher.isOverpassJson(null));
        check("cadena vacía no es JSON", !OsmDataFetcher.isOverpassJson(""));
        check("JSON sin 'elements' no es JSON",
                !OsmDataFetcher.isOverpassJson("{\"foo\":1}"));
        check("array JSON no es JSON",
                !OsmDataFetcher.isOverpassJson("[\"elements\"]"));
        check("texto plano no es JSON",
                !OsmDataFetcher.isOverpassJson("Overpass API error"));
    }

    /** `parse()` de una página de error no lanza y no inventa elementos. */
    private static void parseOfErrorIsEmpty() {
        List<OsmDataFetcher.OsmElement> bad = OsmDataFetcher.parse(KUMI_ERROR_ONE_LINE);
        check("parse(página de error) = 0 elementos", bad != null && bad.isEmpty());

        String good = "{\"elements\":[{\"type\":\"node\",\"id\":7,"
                + "\"lat\":19.5628,\"lon\":-96.9179,"
                + "\"tags\":{\"amenity\":\"hospital\"}}]}";
        List<OsmDataFetcher.OsmElement> ok = OsmDataFetcher.parse(good);
        check("parse(JSON válido) = 1 elemento", ok.size() == 1);
        check("parse(JSON válido) conserva el tipo",
                ok.get(0).kind == OsmDataFetcher.Kind.AMENITY);
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
