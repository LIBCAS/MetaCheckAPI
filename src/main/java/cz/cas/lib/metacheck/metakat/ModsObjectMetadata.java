package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.server.rest.dto.ElementInfoType;
import cz.cas.lib.metacheck.server.rest.dto.ObjectElementInfoResponse;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

final class ModsObjectMetadata {

    private static final String ROOT = "/*[local-name()='mods']";
    private static final String PART = ROOT + "/*[local-name()='part']";
    private static final String PROVENANCE_NS = "https://github.com/DCGM/MetaKat/ns/provenance/1.0";

    record Summary(List<ObjectElementInfoResponse> metadata, Double percentage, Map<String, Integer> provenanceCounts) {
    }

    private ModsObjectMetadata() {
    }

    static Summary extract(String xml, String model) {
        return extract(xml, model, null);
    }

    static Summary extract(String xml, String model, List<String> configuredFields) {
        try {
            Document document = null;
            if (xml != null && !xml.isBlank()) {
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setNamespaceAware(true);
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
                document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            }
            XPath xpath = XPathFactory.newInstance().newXPath();
            List<ObjectElementInfoResponse> metadata = new ArrayList<>();
            if ("page".equals(model)) {
                add(metadata, ElementInfoType.uuid, xpath, document,
                        ROOT + "/*[local-name()='identifier'][@type='uuid']");
                add(metadata, ElementInfoType.pageIndex, xpath, document, detailNumber("pageIndex"));
                add(metadata, ElementInfoType.pageNumber, xpath, document,
                        PART + "/*[local-name()='detail'][@type='pageNumber' or @type='page number']/*[local-name()='number']");
                add(metadata, ElementInfoType.pageType, xpath, document, PART + "/@type",
                        ROOT + "/*[local-name()='genre']/@type");
                add(metadata, ElementInfoType.side, xpath, document, ROOT + "/*[local-name()='note']");
                add(metadata, ElementInfoType.genre, xpath, document, ROOT + "/*[local-name()='genre']");
            } else {
                add(metadata, ElementInfoType.title, xpath, document,
                        ROOT + "/*[local-name()='titleInfo']/*[local-name()='title']");
            }
            Map<String, Integer> counts = new LinkedHashMap<>();
            Double percentage = configuredFields == null || !"page".equals(model) ? confidence(document, xpath, counts)
                    : ConfiguredModsConfidence.calculate(document, xpath, configuredFields, counts);
            return new Summary(metadata, percentage, counts);
        } catch (ParserConfigurationException | SAXException | IOException | XPathExpressionException ex) {
            throw new IllegalArgumentException("Cannot read object metadata from MODS", ex);
        }
    }

    private static Double confidence(Document document, XPath xpath, Map<String, Integer> counts) throws XPathExpressionException {
        if (document == null) {
            return null;
        }
        NodeList assertions = (NodeList) xpath.evaluate(
                ROOT + "/*[local-name()='extension'][@type='metakatProvenance']"
                        + "/*[local-name()='provenance' and namespace-uri()='" + PROVENANCE_NS + "']"
                        + "/*[local-name()='assertion' and namespace-uri()='" + PROVENANCE_NS + "']",
                document, XPathConstants.NODESET);
        Double minimum = null;
        for (int i = 0; i < assertions.getLength(); i++) {
            Element assertion = (Element) assertions.item(i);
            Element event = selectedEvent(assertion);
            String action = event == null ? "unknown" : event.getAttribute("action");
            if (!List.of("annotate", "extract", "classify", "import").contains(action)) {
                action = "unknown";
            }
            counts.merge(action, 1, Integer::sum);
            if (!"extract".equals(action) && !"classify".equals(action)) {
                continue;
            }
            for (var value = event.getFirstChild(); value != null; value = value.getNextSibling()) {
                if (!PROVENANCE_NS.equals(value.getNamespaceURI()) || !"confidence".equals(value.getLocalName())) {
                    continue;
                }
                try {
                    double confidence = Double.parseDouble(value.getTextContent().trim());
                    if (Double.isFinite(confidence) && confidence >= 0 && confidence <= 1) {
                        minimum = minimum == null ? confidence : Math.min(minimum, confidence);
                    }
                } catch (NumberFormatException ignored) {
                    // Malformed confidence is unavailable, never recovered from the original JSON.
                }
            }
        }
        return minimum;
    }

    // An explicit selection always wins, even when it is invalid. For legacy assertions
    // without a selection, prefer manual values, then automatic values, then imports.
    static Element selectedEvent(Element assertion) {
        String selected = assertion.getAttribute("selectedEvent");
        Element fallback = null;
        int bestRank = Integer.MAX_VALUE;
        for (var child = assertion.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element event) || !PROVENANCE_NS.equals(event.getNamespaceURI())
                    || !"event".equals(event.getLocalName())) {
                continue;
            }
            if (!selected.isBlank()) {
                if (selected.equals(event.getAttribute("id"))) {
                    return event;
                }
                continue;
            }
            int rank = switch (event.getAttribute("action")) {
                case "annotate" -> 0;
                case "extract", "classify" -> 1;
                case "import" -> 2;
                default -> 3;
            };
            if (rank <= bestRank) {
                bestRank = rank;
                fallback = event;
            }
        }
        return fallback;
    }

    private static String detailNumber(String type) {
        return PART + "/*[local-name()='detail'][@type='" + type + "']/*[local-name()='number']";
    }

    private static void add(List<ObjectElementInfoResponse> metadata, ElementInfoType field,
            XPath xpath, Document document, String... expressions) throws XPathExpressionException {
        String value = null;
        if (document != null) {
            for (String expression : expressions) {
                String candidate = xpath.evaluate("string((" + expression + ")[1])", document).trim();
                if (!candidate.isEmpty()) {
                    value = candidate;
                    break;
                }
            }
        }
        metadata.add(new ObjectElementInfoResponse(field, value));
    }
}
