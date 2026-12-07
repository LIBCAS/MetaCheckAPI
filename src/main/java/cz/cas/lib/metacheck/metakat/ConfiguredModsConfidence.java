package cz.cas.lib.metacheck.metakat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Evaluates configured page fields against current MODS values and their selected provenance. */
final class ConfiguredModsConfidence {
    private static final String MODS = "http://www.loc.gov/mods/v3";
    private static final String PROVENANCE = "https://github.com/DCGM/MetaKat/ns/provenance/1.0";
    private static final String ROOT = "/*[local-name()='mods' and namespace-uri()='" + MODS + "']";

    private ConfiguredModsConfidence() {}

    static Double calculate(Document document, XPath xpath, List<String> fields, Map<String, Integer> counts)
            throws XPathExpressionException {
        Double minimum = null;
        boolean missing = false;
        for (String field : fields.stream().distinct().toList()) {
            List<Node> values = new ArrayList<>();
            for (String expression : expressions(field)) {
                if (document == null) break;
                NodeList nodes = (NodeList) xpath.evaluate(expression, document, XPathConstants.NODESET);
                for (int i = 0; i < nodes.getLength(); i++) {
                    Node node = nodes.item(i);
                    if (!node.getTextContent().isBlank()) values.add(node);
                }
                if (!values.isEmpty()) break;
            }
            if (values.isEmpty()) {
                missing = true;
                counts.merge("unknown", 1, Integer::sum);
                continue;
            }
            for (Node node : values) {
                Element event = eventFor(node);
                String action = event == null ? "unknown" : event.getAttribute("action");
                if (!List.of("annotate", "extract", "classify", "import").contains(action)) action = "unknown";
                counts.merge(action, 1, Integer::sum);
                if (!"extract".equals(action) && !"classify".equals(action)) continue;
                for (Node child = event.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (!PROVENANCE.equals(child.getNamespaceURI()) || !"confidence".equals(child.getLocalName())) continue;
                    try {
                        double score = Double.parseDouble(child.getTextContent().trim());
                        if (Double.isFinite(score) && score >= 0 && score <= 1) {
                            minimum = minimum == null ? score : Math.min(minimum, score);
                        }
                    } catch (NumberFormatException ignored) {
                        // Unavailable confidence must not be reconstructed from legacy JSON.
                    }
                }
            }
        }
        // A missing configured value takes precedence over confidence and manual/import colors.
        return missing ? null : minimum;
    }

    private static Element eventFor(Node value) {
        Element element = value instanceof Attr attribute ? attribute.getOwnerElement() : (Element) value;
        Element container = element;
        while (!container.hasAttribute("ID")) {
            if (!(container.getParentNode() instanceof Element parent)) return null;
            container = parent;
        }
        int index = 1;
        if (value instanceof Element && element != container) {
            NodeList siblings = container.getElementsByTagNameNS(MODS, element.getLocalName());
            for (int i = 0; i < siblings.getLength(); i++) {
                if (siblings.item(i) == element) { index = i + 1; break; }
            }
        }
        NodeList assertions = value.getOwnerDocument().getElementsByTagNameNS(PROVENANCE, "assertion");
        for (int i = 0; i < assertions.getLength(); i++) {
            Element assertion = (Element) assertions.item(i);
            if (!(assertion.getParentNode() instanceof Element provenance)
                    || !(provenance.getParentNode() instanceof Element extension)
                    || !"extension".equals(extension.getLocalName())
                    || !"metakatProvenance".equals(extension.getAttribute("type"))) continue;
            String position = assertion.getAttribute("index");
            if (assertion.getAttribute("target").equals("#" + container.getAttribute("ID"))
                    && assertion.getAttribute("property").equals(value.getLocalName())
                    && (position.isBlank() ? index == 1 : position.equals(Integer.toString(index)))) {
                return ModsObjectMetadata.selectedEvent(assertion);
            }
        }
        return null;
    }

    private static List<String> expressions(String field) {
        String expression = switch (field) {
            case "uuid" -> path("identifier") + "[@type='uuid']";
            case "pageIndex", "pageNumber" -> path("part", "detail")
                    + (field.equals("pageNumber") ? "[@type='pageNumber' or @type='page number']" : "[@type='pageIndex']")
                    + child("number");
            case "side" -> path("note");
            case "genre" -> path("genre");
            case "pageType" -> null;
            default -> throw new IllegalArgumentException("Unsupported configured metadata field: " + field);
        };
        return field.equals("pageType") ? List.of(path("part") + "/@type", path("genre") + "/@type") : List.of(expression);
    }

    private static String path(String... names) {
        String result = ROOT;
        for (String name : names) result += child(name);
        return result;
    }

    private static String child(String name) {
        return "/*[local-name()='" + name + "' and namespace-uri()='" + MODS + "']";
    }
}
