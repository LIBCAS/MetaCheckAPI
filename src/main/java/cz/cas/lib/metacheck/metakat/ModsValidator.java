package cz.cas.lib.metacheck.metakat;

import java.io.IOException;
import java.io.StringReader;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

public final class ModsValidator {

    private static final String MODS_NS = "http://www.loc.gov/mods/v3";
    private static final Schema SCHEMA = loadSchema();

    private ModsValidator() {
    }

    public static String requireMods(JSONObject metadata) {
        if (!(metadata.opt("mods") instanceof String mods) || mods.isBlank()) {
            throw new IllegalArgumentException("metadata.mods must be a non-empty XML string.");
        }
        validate(mods);
        return mods;
    }

    public static void validate(String mods) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler() {
                @Override
                public void error(SAXParseException ex) throws SAXException {
                    throw ex;
                }

                @Override
                public void fatalError(SAXParseException ex) throws SAXException {
                    throw ex;
                }
            });
            Document document = builder.parse(new InputSource(new StringReader(mods)));
            var root = document.getDocumentElement();
            if (!MODS_NS.equals(root.getNamespaceURI()) || !"mods".equals(root.getLocalName())) {
                throw new IllegalArgumentException("metadata.mods must have a mods root in namespace " + MODS_NS + ".");
            }
            var validator = SCHEMA.newValidator();
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            validator.validate(new DOMSource(document));
        } catch (SAXException | IOException ex) {
            throw new IllegalArgumentException("Invalid MODS XML: " + ex.getMessage(), ex);
        } catch (ParserConfigurationException ex) {
            throw new IllegalStateException("Cannot configure MODS validation", ex);
        }
    }

    private static Schema loadSchema() {
        var resource = ModsValidator.class.getResource("mods/mods-3-8.xsd");
        if (resource == null) {
            throw new IllegalStateException("MODS 3.8 schema not found");
        }
        try {
            SchemaFactory factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "file,jar");
            return factory.newSchema(resource);
        } catch (SAXException ex) {
            throw new IllegalStateException("Cannot load MODS 3.8 schema", ex);
        }
    }
}
