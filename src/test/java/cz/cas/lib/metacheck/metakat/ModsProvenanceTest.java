package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

class ModsProvenanceTest {
    private static final String ORIGINAL = """
            <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
              <titleInfo ID="TITLE"><title>Old title</title></titleInfo>
              <note ID="NOTE">Other value</note>
              <extension type="metakatProvenance"><p:provenance version="1.0">
                <p:assertion target="#TITLE" property="title" index="1" selectedEvent="E1">
                  <p:event id="E1" action="extract"><p:observedValue>Old title</p:observedValue><p:confidence>0.2</p:confidence></p:event>
                </p:assertion>
                <p:assertion target="#NOTE" property="note" index="1" selectedEvent="E2">
                  <p:event id="E2" action="classify"><p:confidence>0.8</p:confidence></p:event>
                </p:assertion>
              </p:provenance></extension>
            </mods>
            """;

    @Test
    void editPreservesHistorySelectsAnnotationAndKeepsOtherConfidence() throws Exception {
        String edited = ModsProvenance.annotate(ORIGINAL, ORIGINAL.replace("<title>Old title</title>", "<title>New &amp; title</title>"));
        ModsValidator.validate(edited);
        assertEquals("New & title", value(edited, "string(//*[local-name()='title'])"));
        assertEquals("1", value(edited, "count(//*[local-name()='event'][@id='E1'])"));
        assertEquals("1", value(edited, "count(//*[local-name()='event'][@action='annotate'])"));
        assertEquals("New & title", value(edited, "string(//*[local-name()='event'][@action='annotate']/*[local-name()='observedValue'])"));
        String selected = value(edited, "string(//*[local-name()='assertion'][@target='#TITLE']/@selectedEvent)");
        assertTrue(selected.startsWith("E_"));
        java.time.Instant.parse(value(edited, "string(//*[local-name()='event'][@action='annotate']/*[local-name()='eventDateTime'])"));
        assertEquals(0.8, ModsObjectMetadata.extract(edited, "title").percentage());
        assertEquals(java.util.Map.of("annotate", 1, "classify", 1), ModsObjectMetadata.extract(edited, "title").provenanceCounts());
        String second = ModsProvenance.annotate(edited, edited.replace("<title>New &amp; title</title>", "<title>Final title</title>"));
        assertEquals("2", value(second, "count(//*[local-name()='event'][@action='annotate'])"));
        assertEquals("1", value(second, "count(//*[local-name()='assertion'][@target='#TITLE'])"));
    }

    @Test
    void editingWithoutSubmittedHistoryRetainsOldEventsAndTargets() throws Exception {
        String edited = ModsProvenance.annotate(ORIGINAL, """
                <mods xmlns="http://www.loc.gov/mods/v3"><titleInfo><title>New title</title></titleInfo><note>Other value</note></mods>
                """);
        ModsValidator.validate(edited);
        assertEquals("1", value(edited, "count(//*[local-name()='event'][@id='E1'])"));
        assertEquals("TITLE", value(edited, "string(//*[local-name()='titleInfo']/@ID)"));
        assertEquals("NOTE", value(edited, "string(//*[local-name()='note']/@ID)"));
        assertEquals(0.8, ModsObjectMetadata.extract(edited, "title").percentage());
    }

    @Test
    void newValuesGetAnnotationsAndRepeatedSaveDoesNotAddEvents() throws Exception {
        String original = "<mods xmlns='http://www.loc.gov/mods/v3'><note>left</note></mods>";
        String annotated = ModsProvenance.annotate(original, original.replace("left", "right"));
        ModsValidator.validate(annotated);
        assertNull(ModsObjectMetadata.extract(annotated, "page").percentage());
        assertEquals("1", value(annotated, "count(//*[local-name()='event'][@action='annotate'])"));
        String savedAgain = ModsProvenance.annotate(annotated, annotated);
        assertEquals("1", value(savedAgain, "count(//*[local-name()='event'])"));
    }

    @Test
    void removedValueKeepsHistoryWithoutDanglingTarget() throws Exception {
        String annotated = ModsProvenance.annotate(ORIGINAL, ORIGINAL.replace("<titleInfo ID=\"TITLE\"><title>Old title</title></titleInfo>", ""));
        ModsValidator.validate(annotated);
        assertEquals("0", value(annotated, "count(//*[local-name()='assertion'][@target='#TITLE'])"));
        assertEquals("1", value(annotated, "count(//*[local-name()='event'][@id='E1'])"));
    }

    private static String value(String xml, String expression) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        return XPathFactory.newInstance().newXPath().evaluate(expression, document);
    }

    @Test
    void attributeEditUpdatesExistingClassificationAssertion() throws Exception {
        String original = """
                <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <genre ID="GENRE_1" type="frontCover">page</genre>
                  <extension type="metakatProvenance"><p:provenance version="1.0">
                    <p:assertion target="#GENRE_1" property="type" index="1" selectedEvent="E1">
                      <p:event id="E1" action="classify"><p:confidence>0.998</p:confidence></p:event>
                    </p:assertion>
                  </p:provenance></extension>
                </mods>
                """;
        String annotated = ModsProvenance.annotate(original, original.replace("type=\"frontCover\"", "type=\"normalPage\""));
        ModsValidator.validate(annotated);
        assertEquals("1", value(annotated, "count(//*[local-name()='assertion'])"));
        assertEquals("normalPage", value(annotated, "string(//*[local-name()='event'][@action='annotate']/*[local-name()='observedValue'])"));
        assertNull(ModsObjectMetadata.extract(annotated, "page").percentage());
    }

    @Test
    void reorderingIdentifiedContainersDoesNotChangeValuesOrAddAnnotations() throws Exception {
        String reordered = ORIGINAL.replace("<titleInfo ID=\"TITLE\"><title>Old title</title></titleInfo>\n  <note ID=\"NOTE\">Other value</note>",
                "<note ID=\"NOTE\">Other value</note>\n  <titleInfo ID=\"TITLE\"><title>Old title</title></titleInfo>");
        assertNotEquals(ORIGINAL, reordered);
        String annotated = ModsProvenance.annotate(ORIGINAL, reordered);
        assertEquals("0", value(annotated, "count(//*[local-name()='event'][@action='annotate'])"));
        assertEquals(0.2, ModsObjectMetadata.extract(annotated, "title").percentage());
    }
}
