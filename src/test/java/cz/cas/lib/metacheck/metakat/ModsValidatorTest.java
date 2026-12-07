package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ModsValidatorTest {

    @Test
    void acceptsModsWithProvenanceAndIgnoresExternalSchemaHint() {
        assertDoesNotThrow(() -> ModsValidator.validate("""
                <m:mods xmlns:m="http://www.loc.gov/mods/v3" version="3.8"
                    xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                    xsi:schemaLocation="http://www.loc.gov/mods/v3 https://invalid.example/mods.xsd">
                  <m:titleInfo><m:title>Příliš &amp; žluťoučký</m:title></m:titleInfo>
                  <m:extension type="metakatProvenance"><p:provenance version="1.0">
                    <p:assertion selectedEvent="edited"><p:event id="edited" action="edit"/></p:assertion>
                  </p:provenance></m:extension>
                </m:mods>
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<mods>",
        "<mods/>",
        "<mods xmlns='urn:wrong'/>",
        "<titleInfo xmlns='http://www.loc.gov/mods/v3'><title>Wrong root</title></titleInfo>",
        "<mods xmlns='http://www.loc.gov/mods/v3'><unknown/></mods>",
        "<mods xmlns='http://www.loc.gov/mods/v3'><titleInfo><genre>page</genre></titleInfo></mods>",
        "<mods xmlns='http://www.loc.gov/mods/v3' version='99'/>",
        "<!DOCTYPE mods [<!ENTITY xxe SYSTEM 'file:///does-not-exist'>]><mods xmlns='http://www.loc.gov/mods/v3'><note>&xxe;</note></mods>",
        "<!DOCTYPE mods SYSTEM 'https://invalid.example/mods.dtd'><mods xmlns='http://www.loc.gov/mods/v3'/>"
    })
    void rejectsMalformedNonModsAndSchemaInvalidXml(String xml) {
        assertThrows(IllegalArgumentException.class, () -> ModsValidator.validate(xml));
    }
}
