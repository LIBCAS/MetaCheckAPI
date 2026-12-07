package cz.cas.lib.metacheck.metakat;

import java.util.Set;
import javax.xml.XMLConstants;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Applies field patches to MODS without asking the client to send XML. */
final class ModsFieldEditor {
    private static final String MODS = "http://www.loc.gov/mods/v3";
    private static final Set<String> PAGE_FIELDS = Set.of("pageIndex", "pageNumber", "pageType", "side", "genre");
    private static final Set<String> TITLE_FIELDS = Set.of("title", "subTitle", "partName", "partNumber");

    private ModsFieldEditor() {
    }

    static String update(String original, String model, String field, String value) {
        if (field == null || value == null || value.isBlank()) {
            throw new IllegalArgumentException("field and value must not be blank.");
        }
        if (!PAGE_FIELDS.contains(field) && !TITLE_FIELDS.contains(field)) {
            throw new IllegalArgumentException("Unsupported bulk metadata field: " + field);
        }
        if (PAGE_FIELDS.contains(field) && !"page".equals(model)) {
            throw new IllegalArgumentException("Field " + field + " is only supported for page objects.");
        }
        if ("pageIndex".equals(field)) {
            try {
                if (Integer.parseInt(value) < 1) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("pageIndex must be a positive integer.");
            }
        }
        try {
            Document document = ModsProvenance.parse(original == null || original.isBlank()
                    ? "<mods xmlns='" + MODS + "'/>" : original);
            Element root = document.getDocumentElement();
            Element container;
            Element element;
            String attribute = null;
            if (TITLE_FIELDS.contains(field)) {
                container = child(root, "titleInfo");
                element = child(container, field);
            } else if ("pageIndex".equals(field) || "pageNumber".equals(field)) {
                container = null;
                Element detail = null;
                for (Node part = root.getFirstChild(); part != null && detail == null; part = part.getNextSibling()) {
                    if (is(part, "part")) {
                        for (Node candidate = part.getFirstChild(); candidate != null; candidate = candidate.getNextSibling()) {
                            if (is(candidate, "detail") && (field.equals(((Element) candidate).getAttribute("type"))
                                    || ("pageNumber".equals(field) && "page number".equals(((Element) candidate).getAttribute("type"))))) {
                                container = (Element) part;
                                detail = (Element) candidate;
                                break;
                            }
                        }
                    }
                }
                if (detail == null) {
                    container = child(root, "part");
                    detail = append(container, "detail");
                    detail.setAttribute("type", field);
                }
                element = child(detail, "number");
            } else if ("pageType".equals(field)) {
                // Match the same representations and priority as the object summary.
                container = findChildWithAttribute(root, "part", "type");
                if (container == null) {
                    container = child(root, "genre");
                    if (container.getTextContent().isBlank()) {
                        container.setTextContent("page");
                    }
                }
                element = container;
                attribute = "type";
            } else {
                container = child(root, "side".equals(field) ? "note" : "genre");
                element = container;
            }

            // An explicit bulk assignment also confirms an unchanged value manually.
            if (attribute == null) {
                element.setTextContent(value);
            } else {
                element.setAttribute(attribute, value);
            }
            int index = 1;
            if (element != container) {
                var siblings = container.getElementsByTagNameNS(MODS, element.getLocalName());
                for (int i = 0; i < siblings.getLength(); i++) {
                    if (siblings.item(i) == element) {
                        index = i + 1;
                        break;
                    }
                }
            }
            ModsProvenance.annotateValue(document, container, attribute == null ? element.getLocalName() : attribute,
                    index, value, element.getAttributeNS(XMLConstants.XML_NS_URI, "lang"), field);
            return ModsProvenance.serialize(document);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Cannot update MODS field " + field + ": " + ex.getMessage(), ex);
        }
    }

    private static Element child(Element parent, String name) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (is(child, name)) {
                return (Element) child;
            }
        }
        return append(parent, name);
    }

    private static Element findChildWithAttribute(Element parent, String name, String attribute) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (is(child, name) && ((Element) child).hasAttribute(attribute)) {
                return (Element) child;
            }
        }
        return null;
    }

    private static Element append(Element parent, String name) {
        Element child = parent.getOwnerDocument().createElementNS(MODS, "mods:" + name);
        parent.appendChild(child);
        return child;
    }

    private static boolean is(Node node, String name) {
        return node instanceof Element && MODS.equals(node.getNamespaceURI()) && name.equals(node.getLocalName());
    }
}
