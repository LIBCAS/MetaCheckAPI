MODS 3.8 validation schemas, bundled for offline validation:

- mods-3-8.xsd: https://www.loc.gov/standards/mods/v3/mods-3-8.xsd
- xml.xsd: https://www.loc.gov/mods/xml.xsd
- xlink.xsd: compatible METS XLink schema from the local ProArc project,
  proarc-mods/src/main/resources/cz/cas/lib/proarc/mods/xlink.xsd.

Downloaded 2026-11-30. Import locations in the MODS schema point to
the bundled files instead of remote URLs. Custom extension content is accepted
according to the MODS schema's lax validation rule.
