package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.*;

import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ModsFieldEditorTest {
    private static final String MODS = "<mods xmlns='http://www.loc.gov/mods/v3'/>";

    @Test
    void pageIndexCreatesMissingBodyAndProvenanceWithCorrectTarget() throws Exception {
        String xml = ModsFieldEditor.update(MODS, "page", "pageIndex", "12");
        ModsValidator.validate(xml);
        assertEquals("12", value(xml, "string(//*[local-name()='detail'][@type='pageIndex']/*[local-name()='number'])"));
        String partId = value(xml, "string(//*[local-name()='part']/@ID)");
        assertFalse(partId.isEmpty());
        assertEquals("#" + partId, value(xml, "string(//*[local-name()='assertion']/@target)"));
        assertEquals("number", value(xml, "string(//*[local-name()='assertion']/@property)"));
        assertEquals("1", value(xml, "string(//*[local-name()='assertion']/@index)"));
        assertEquals("1", value(xml, "count(//*[local-name()='assertion'])"));
        assertEquals("pageIndex", value(xml, "string(//*[local-name()='event']/@field)"));
        assertEquals("annotate", value(xml, "string(//*[local-name()='event']/@action)"));
        assertEquals("12", value(xml, "string(//*[local-name()='observedValue'])"));
        java.time.Instant.parse(value(xml, "string(//*[local-name()='eventDateTime'])"));
        assertEquals("annotationTool", value(xml, "string(//*[local-name()='source']/@role)"));
        assertFalse(value(xml, "string(//*[local-name()='source']/@version)").isEmpty());
        assertEquals(value(xml, "string(//*[local-name()='event']/@id)"),
                value(xml, "string(//*[local-name()='assertion']/@selectedEvent)"));
        assertNull(ModsObjectMetadata.extract(xml, "page").percentage());
    }

    @Test
    void existingAssertionReceivesNewEventAndPreservesHistoryAndOtherValues() throws Exception {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <part ID="PART"><detail type="pageNumber"><number>old</number></detail>
                    <detail type="pageIndex"><number>5</number></detail></part>
                  <extension type="metakatProvenance"><p:provenance version="1.0">
                    <p:assertion target="#PART" property="number" index="2" selectedEvent="old">
                      <p:event id="old" action="extract"><p:confidence>0.7</p:confidence></p:event>
                    </p:assertion>
                  </p:provenance></extension>
                </mods>
                """;
        String updated = ModsFieldEditor.update(xml, "page", "pageIndex", "8");
        ModsValidator.validate(updated);
        assertEquals("1", value(updated, "count(//*[local-name()='assertion'])"));
        assertEquals("2", value(updated, "count(//*[local-name()='event'])"));
        assertEquals("1", value(updated, "count(//*[local-name()='event'][@id='old'])"));
        assertEquals("2", value(updated, "string(//*[local-name()='assertion']/@index)"));
        assertEquals("old", value(updated, "string(//*[local-name()='detail'][@type='pageNumber']/*[local-name()='number'])"));
        assertEquals("8", value(updated, "string(//*[local-name()='detail'][@type='pageIndex']/*[local-name()='number'])"));
        assertNotEquals("old", value(updated, "string(//*[local-name()='assertion']/@selectedEvent)"));
    }

    @Test
    void unchangedExplicitValueStillCreatesMissingAssertion() throws Exception {
        String original = "<mods xmlns='http://www.loc.gov/mods/v3'><part><detail type='pageIndex'><number>3</number></detail></part></mods>";
        String xml = ModsFieldEditor.update(original, "page", "pageIndex", "3");
        ModsValidator.validate(xml);
        assertEquals("1", value(xml, "count(//*[local-name()='event'][@action='annotate'])"));
    }

    @ParameterizedTest
    @CsvSource({"pageIndex,2,number", "pageNumber,iv,number", "pageType,normalPage,type", "side,left,note",
            "genre,reprePage,genre", "title,Title,title", "subTitle,Subtitle,subTitle", "partName,Part,partName", "partNumber,2,partNumber"})
    void supportsFieldMappingsWithValidMods(String field, String content, String property) throws Exception {
        String xml = ModsFieldEditor.update(MODS, "page", field, content);
        ModsValidator.validate(xml);
        assertEquals(content, value(xml, "string(//*[local-name()='observedValue'])"));
        assertEquals(property, value(xml, "string(//*[local-name()='assertion']/@property)"));
        assertEquals("1", value(xml, "count(//*[local-name()='event'])"));
    }

    @Test
    void rejectsInvalidIndexUnsupportedFieldsAndWrongModels() {
        for (String index : java.util.List.of("0", "-1", "1.2", "abc")) {
            assertThrows(IllegalArgumentException.class, () -> ModsFieldEditor.update(MODS, "page", "pageIndex", index));
        }
        assertThrows(IllegalArgumentException.class, () -> ModsFieldEditor.update(MODS, "page", "uuid", "changed"));
        assertThrows(IllegalArgumentException.class, () -> ModsFieldEditor.update(MODS, "volume", "pageIndex", "1"));
    }

    private static String value(String xml, String expression) throws Exception {
        return XPathFactory.newInstance().newXPath().evaluate(expression, ModsProvenance.parse(xml));
    }
}
