package cz.cas.lib.metacheck.metakat;

import java.io.StringReader;
import java.io.StringWriter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/** Adds manual provenance to changed MODS values while retaining server-side history. */
final class ModsProvenance {
    private static final String MODS = "http://www.loc.gov/mods/v3";
    private static final String MKP = "https://github.com/DCGM/MetaKat/ns/provenance/1.0";

    private ModsProvenance() {
    }

    static String annotate(String original, String edited) {
        try {
            Document before = original == null || original.isBlank() ? null : parse(original);
            Document after = parse(edited);
            Map<String, Value> oldValues = values(before, false);
            Map<String, Value> newValues = values(after, false);
            for (var entry : newValues.entrySet()) {
                Value previous = oldValues.get(entry.getKey());
                Element container = entry.getValue().container;
                if (previous != null && !container.hasAttribute("ID") && previous.container.hasAttribute("ID")) {
                    container.setAttribute("ID", previous.container.getAttribute("ID"));
                }
            }
            oldValues = values(before, true);
            newValues = values(after, true);
            // Editors may omit the provenance extension. The stored history remains authoritative.
            List<Element> history = provenanceExtensions(before);
            if (!history.isEmpty()) {
                for (Element extension : provenanceExtensions(after)) {
                    extension.getParentNode().removeChild(extension);
                }
                for (Element extension : history) {
                    after.getDocumentElement().appendChild(after.importNode(extension, true));
                }
            }
            boolean changed = false;
            var keys = new LinkedHashSet<>(oldValues.keySet());
            keys.addAll(newValues.keySet());
            for (String key : keys) {
                Value oldValue = oldValues.get(key);
                Value newValue = newValues.get(key);
                if (oldValue != null && newValue != null && oldValue.text.equals(newValue.text)
                        && oldValue.language.equals(newValue.language)) {
                    continue;
                }
                Value reference = oldValue == null ? newValue : oldValue;
                Element assertion = findAssertion(after, reference);
                if (assertion == null) {
                    assertion = after.createElementNS(MKP, "mkp:assertion");
                    provenance(after).appendChild(assertion);
                }
                if (newValue == null) {
                    // A removed value has no target in the body, but retains its history.
                    assertion.removeAttribute("target");
                } else {
                    Element container = newValue.container;
                    if (!container.hasAttribute("ID")) {
                        String previousId = oldValue == null ? "" : oldValue.container.getAttribute("ID");
                        container.setAttribute("ID", previousId.isEmpty() ? id("MC_") : previousId);
                    }
                    assertion.setAttribute("target", "#" + container.getAttribute("ID"));
                }
                assertion.setAttribute("property", reference.property);
                assertion.setAttribute("index", Integer.toString(reference.index));
                appendAnnotation(assertion, newValue == null ? "" : newValue.text,
                        newValue == null ? "" : newValue.language, null);
                changed = true;
            }
            if (!changed && history.isEmpty()) {
                return edited;
            }
            return serialize(after);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Cannot record MODS annotation: " + ex.getMessage(), ex);
        }
    }

    static String serialize(Document document) throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        var transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        StringWriter output = new StringWriter();
        transformer.transform(new DOMSource(document), new StreamResult(output));
        return output.toString();
    }

    static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    static void annotateValue(Document document, Element container, String property, int index,
            String value, String language, String field) {
        provenance(document);
        if (!container.hasAttribute("ID")) {
            container.setAttribute("ID", id("MC_"));
        }
        Element assertion = findAssertion(document, new Value(container, property, index, value, language));
        if (assertion == null) {
            assertion = append(provenance(document), "assertion", null);
        }
        assertion.setAttribute("target", "#" + container.getAttribute("ID"));
        assertion.setAttribute("property", property);
        assertion.setAttribute("index", Integer.toString(index));
        appendAnnotation(assertion, value, language, field);
    }

    private static void appendAnnotation(Element assertion, String value, String language, String field) {
        Element event = append(assertion, "event", null);
        event.setAttribute("id", id("E_"));
        event.setAttribute("action", "annotate");
        if (field != null) {
            event.setAttribute("field", field);
        }
        append(event, "eventDateTime", Instant.now().toString());
        Element observed = append(event, "observedValue", value);
        if (!language.isEmpty()) {
            observed.setAttributeNS(XMLConstants.XML_NS_URI, "xml:lang", language);
        }
        Element source = append(event, "source", null);
        source.setAttribute("type", "software");
        source.setAttribute("role", "annotationTool");
        source.setAttribute("name", "Metacheck");
        String version = ModsProvenance.class.getPackage().getImplementationVersion();
        source.setAttribute("version", Objects.requireNonNullElse(version, "development"));
        assertion.setAttribute("selectedEvent", event.getAttribute("id"));
    }

    private record Value(Element container, String property, int index, String text, String language) {
    }

    private static Map<String, Value> values(Document document, boolean stableIds) {
        Map<String, Value> values = new LinkedHashMap<>();
        if (document != null) {
            collect(document.getDocumentElement(), "", null, values, stableIds);
        }
        return values;
    }

    private static void collect(Element element, String path, Element container, Map<String, Value> values, boolean stableIds) {
        if (!MODS.equals(element.getNamespaceURI()) || "extension".equals(element.getLocalName())) {
            return;
        }
        if (element.getParentNode() instanceof Element parent && "mods".equals(parent.getLocalName())) {
            container = element;
        }
        if (element.hasAttribute("ID") && element.getParentNode() instanceof Element) {
            container = element;
            if (stableIds) {
                path = "#" + element.getAttribute("ID");
            }
        }
        if (container != null) {
            var attributes = element.getAttributes();
            for (int i = 0; i < attributes.getLength(); i++) {
                Node attribute = attributes.item(i);
                if (attribute.getNamespaceURI() == null && !"ID".equals(attribute.getNodeName())) {
                    put(values, path + "/@" + attribute.getNodeName(), container, element,
                            attribute.getNodeName(), attribute.getNodeValue());
                }
            }
        }
        Map<String, Integer> indices = new LinkedHashMap<>();
        boolean leaf = true;
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element nested) {
                leaf = false;
                int index = indices.merge(nested.getNodeName(), 1, Integer::sum);
                collect(nested, path + "/" + nested.getLocalName() + "[" + index + "]", container, values, stableIds);
            }
        }
        if (leaf && container != null) {
            put(values, path, container, element, element.getLocalName(), element.getTextContent());
        }
    }

    private static void put(Map<String, Value> values, String key, Element container, Element element,
            String property, String text) {
        // Property indices are relative to the target container, as in the MetaKat format.
        String name = element.getLocalName();
        int index = 1;
        if (element != container) {
            var siblings = container.getElementsByTagNameNS(MODS, name);
            for (int i = 0; i < siblings.getLength(); i++) {
                if (siblings.item(i) == element) {
                    index = i + 1;
                    break;
                }
            }
        }
        values.put(key, new Value(container, property, index, text,
                element.getAttributeNS(XMLConstants.XML_NS_URI, "lang")));
    }

    private static Element findAssertion(Document document, Value value) {
        String target = "#" + value.container.getAttribute("ID");
        if ("#".equals(target)) {
            return null;
        }
        var assertions = document.getElementsByTagNameNS(MKP, "assertion");
        for (int i = 0; i < assertions.getLength(); i++) {
            Element assertion = (Element) assertions.item(i);
            String index = assertion.getAttribute("index");
            if (target.equals(assertion.getAttribute("target"))
                    && value.property.equals(assertion.getAttribute("property"))
                    && (index.isEmpty() ? value.index == 1 : index.equals(Integer.toString(value.index)))) {
                return assertion;
            }
        }
        return null;
    }

    private static List<Element> provenanceExtensions(Document document) {
        List<Element> result = new ArrayList<>();
        if (document != null) {
            for (Node child = document.getDocumentElement().getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element element && MODS.equals(element.getNamespaceURI())
                        && "extension".equals(element.getLocalName())
                        && "metakatProvenance".equals(element.getAttribute("type"))) {
                    result.add(element);
                }
            }
        }
        return result;
    }

    private static Element provenance(Document document) {
        List<Element> extensions = provenanceExtensions(document);
        Element extension;
        if (extensions.isEmpty()) {
            extension = document.createElementNS(MODS, "mods:extension");
            extension.setAttribute("type", "metakatProvenance");
            document.getDocumentElement().appendChild(extension);
        } else {
            extension = extensions.getFirst();
        }
        var nodes = extension.getElementsByTagNameNS(MKP, "provenance");
        if (nodes.getLength() > 0) {
            Element provenance = (Element) nodes.item(0);
            if (!provenance.hasAttribute("version")) {
                provenance.setAttribute("version", "1.0");
            }
            return provenance;
        }
        Element provenance = append(extension, "provenance", null);
        provenance.setAttribute("version", "1.0");
        return provenance;
    }

    private static Element append(Element parent, String name, String text) {
        Element child = parent.getOwnerDocument().createElementNS(MKP, "mkp:" + name);
        if (text != null) {
            child.setTextContent(text);
        }
        parent.appendChild(child);
        return child;
    }

    private static String id(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }
}
