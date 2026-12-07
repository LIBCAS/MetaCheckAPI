package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ModsObjectMetadataTest {

    @Test
    void configuredPageFieldsIgnoreUnconfiguredProvenanceAndRequireValues() {
        String xml = mods("0.9").replace("<mods:extension", """
                <mods:note ID="side">left</mods:note>
                <mods:extension""").replace("<p:assertion selectedEvent=", """
                <p:assertion target="#side" property="note" selectedEvent="side-event">
                  <p:event id="side-event" action="extract"><p:confidence>0.95</p:confidence></p:event>
                </p:assertion>
                <p:assertion selectedEvent=""");
        assertEquals(0.95, ModsObjectMetadata.extract(xml, "page", java.util.List.of("side")).percentage());
        assertEquals(java.util.Map.of("extract", 1),
                ModsObjectMetadata.extract(xml, "page", java.util.List.of("side")).provenanceCounts());
        assertNull(ModsObjectMetadata.extract(xml, "page", java.util.List.of("pageNumber")).percentage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"article", "chapter", "issue", "supplement", "title", "volume"})
    void otherModelsKeepConfidenceIndependentOfConfiguredPageFields(String model) {
        assertEquals(0.9, ModsObjectMetadata.extract(mods("0.9"), model,
                java.util.List.of("pageNumber")).percentage());
    }

    @Test
    void confidenceUsesMinimumOfSelectedEventsForAnyModel() {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <extension type="metakatProvenance"><p:provenance>
                    <p:assertion selectedEvent="current">
                      <p:event action="extract" id="old"><p:confidence>0.01</p:confidence></p:event>
                      <p:event action="extract" id="current"><p:confidence>0.92</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion selectedEvent="second">
                      <p:event action="extract" id="second"><p:confidence>0.73</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion selectedEvent="missing">
                      <p:event action="extract" id="unselected"><p:confidence>0.02</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion><p:event id="history"><p:confidence>0.03</p:confidence></p:event></p:assertion>
                  </p:provenance></extension>
                </mods>
                """;
        assertEquals(0.73, ModsObjectMetadata.extract(xml, "page").percentage());
        assertEquals(0.73, ModsObjectMetadata.extract(xml, "volume").percentage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "0.49937868118286133"})
    void confidencePreservesValidValuesIncludingBoundaries(String value) {
        assertEquals(Double.valueOf(value), ModsObjectMetadata.extract(mods(value), "page").percentage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "invalid", "NaN", "Infinity", "-0.1", "1.1"})
    void confidenceIsNullWhenSelectedValueIsInvalid(String value) {
        assertNull(ModsObjectMetadata.extract(mods(value), "page").percentage());
    }

    @Test
    void confidenceIsNullWithoutProvenance() {
        assertNull(ModsObjectMetadata.extract(null, "page").percentage());
        assertNull(ModsObjectMetadata.extract("<mods xmlns='http://www.loc.gov/mods/v3'/>", "page").percentage());
        assertNull(ModsObjectMetadata.extract(mods("0.9").replace("metakatProvenance", "other"), "page").percentage());
        assertNull(ModsObjectMetadata.extract(mods("0.9").replace(
                "https://github.com/DCGM/MetaKat/ns/provenance/1.0", "urn:other"), "page").percentage());
    }

    private static String mods(String confidence) {
        return """
                <mods:mods xmlns:mods="http://www.loc.gov/mods/v3"
                  xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <mods:extension type="metakatProvenance"><p:provenance>
                    <p:assertion selectedEvent="selected"><p:event action="extract" id="selected">
                      <p:confidence>%s</p:confidence>
                    </p:event></p:assertion>
                  </p:provenance></mods:extension>
                </mods:mods>
                """.formatted(confidence);
    }

    @Test
    void selectionWinsOverActionPriorityAndManualOrImportedScoresAreIgnored() {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <extension type="metakatProvenance"><p:provenance>
                    <p:assertion selectedEvent="auto">
                      <p:event id="manual" action="annotate"><p:confidence>0.01</p:confidence></p:event>
                      <p:event id="auto" action="extract"><p:confidence>0.8</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion selectedEvent="manual">
                      <p:event id="manual" action="annotate"><p:confidence>0.02</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion selectedEvent="import">
                      <p:event id="import" action="import"><p:confidence>0.03</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion selectedEvent="classification">
                      <p:event id="classification" action="classify"><p:confidence>0.7</p:confidence></p:event>
                    </p:assertion>
                  </p:provenance></extension>
                </mods>
                """;
        var summary = ModsObjectMetadata.extract(xml, "page");
        assertEquals(0.7, summary.percentage());
        assertEquals(java.util.Map.of("extract", 1, "annotate", 1, "import", 1, "classify", 1), summary.provenanceCounts());
    }

    @Test
    void missingSelectionUsesPriorityButBrokenSelectionAndUnknownActionsDoNotUseScores() {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <extension type="metakatProvenance"><p:provenance>
                    <p:assertion>
                      <p:event id="a" action="annotate"/>
                      <p:event id="b" action="extract"><p:confidence>0.01</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion>
                      <p:event id="c" action="import"/>
                      <p:event id="d" action="extract"><p:confidence>0.6</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion><p:event id="e" action="import"/></p:assertion>
                    <p:assertion selectedEvent="missing">
                      <p:event id="f" action="extract"><p:confidence>0.02</p:confidence></p:event>
                    </p:assertion>
                    <p:assertion selectedEvent="g">
                      <p:event id="g"><p:confidence>0.03</p:confidence></p:event>
                    </p:assertion>
                  </p:provenance></extension>
                </mods>
                """;
        var summary = ModsObjectMetadata.extract(xml, "page");
        assertEquals(0.6, summary.percentage());
        assertEquals(java.util.Map.of("annotate", 1, "extract", 1, "import", 1, "unknown", 2), summary.provenanceCounts());
        assertNull(ModsObjectMetadata.extract(mods("0.9").replace("action=\"extract\"", "action=\"annotate\""), "page").percentage());
    }
}
