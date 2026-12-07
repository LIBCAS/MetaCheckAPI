package cz.cas.lib.metacheck.metakat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Edits logical hierarchy while retaining original scans, MODS and detection mappings.
 */
public final class MetakatStructure {
    private static final Set<String> INFO_FIELDS = Set.of("type", "hierarchy", "pageIndex", "batch_index",
            "pageIndexStart", "pageIndexEnd", "page_id");
    private static final Set<String> NEW_TYPES = Set.of("volume", "issue", "supplement", "chapter", "article");

    private MetakatStructure() {
    }

    public static Map<String, Object> read(JSONObject metakat) {
        Map<String, JSONObject> nodes = index(elements(metakat));
        JSONArray result = new JSONArray();
        for (JSONObject element : nodes.values()) {
            JSONObject node = new JSONObject().put("id", element.getString("id"));
            for (String key : INFO_FIELDS) {
                if (element.has(key)) node.put(key, element.get(key));
            }
            node.put("parent_id", element.opt("parent_id") == null ? JSONObject.NULL : element.get("parent_id"));
            node.put("allowedChildren", StructureRules.children(element, nodes));
            node.put("canDelete", !"page".equals(element.optString("type")) && !node.isNull("parent_id"));
            result.put(node);
        }
        return new JSONObject().put("elements", result).put("revision", revision(nodes)).toMap();
    }

    public static void replace(JSONObject metakat, JSONObject structure) {
        if (!Set.of("elements", "revision").containsAll(structure.keySet())) {
            throw new IllegalArgumentException("Structure accepts only elements and revision.");
        }
        Map<String, JSONObject> existing = index(elements(metakat));
        if (structure.has("revision") && !revision(existing).equals(structure.optString("revision"))) {
            throw new ConcurrentModificationException("Structure changed. Reload it before saving.");
        }
        Map<String, JSONObject> proposed = index(elements(structure));
        for (var entry : proposed.entrySet()) {
            JSONObject node = entry.getValue();
            if (!node.has("parent_id"))
                throw new IllegalArgumentException("parent_id is required; use null for a root.");
            if (!node.isNull("parent_id")) id(node.get("parent_id"));
            JSONObject original = existing.get(entry.getKey());
            if (original == null) validateNew(node);
            else validateExisting(node, original, existing);
        }
        for (var entry : existing.entrySet()) {
            if (!proposed.containsKey(entry.getKey()) && ("page".equals(entry.getValue().optString("type"))
                    || entry.getValue().isNull("parent_id"))) {
                throw new IllegalArgumentException("Scanned pages and root objects cannot be deleted.");
            }
        }
        Set<String> checked = new HashSet<>();
        for (JSONObject node : proposed.values()) {
            Set<String> path = new HashSet<>();
            JSONObject current = node;
            while (current != null && !checked.contains(current.getString("id"))) {
                if (!path.add(current.getString("id")))
                    throw new IllegalArgumentException("Structure contains a cycle.");
                String parentId = current.optString("parent_id", "");
                current = proposed.get(parentId);
                if (!parentId.isEmpty() && current == null)
                    throw new IllegalArgumentException("Unknown parent: " + parentId);
            }
            checked.addAll(path);
        }
        Map<String, JSONObject> effective = new LinkedHashMap<>();
        for (var entry : proposed.entrySet()) {
            JSONObject original = existing.get(entry.getKey());
            JSONObject node = original == null ? new JSONObject(entry.getValue().toString()) : new JSONObject(original.toString());
            node.put("parent_id", entry.getValue().get("parent_id"));
            effective.put(entry.getKey(), node);
        }
        for (var entry : effective.entrySet()) {
            JSONObject node = entry.getValue();
            JSONObject original = existing.get(entry.getKey());
            String parentId = node.optString("parent_id", "");
            boolean changedParent = original == null || !parentId.equals(original.optString("parent_id", ""));
            // Legacy MetaKat links may differ from NDK rules. New links must be valid.
            if (changedParent && (parentId.isEmpty() || !StructureRules.accepts(effective.get(parentId), node, effective))) {
                throw new IllegalArgumentException("ProArc does not allow " + node.optString("type") + " under parent " + parentId);
            }
            if (changedParent) {
                for (JSONObject child : effective.values()) {
                    if (entry.getKey().equals(child.optString("parent_id"))
                            && !StructureRules.accepts(node, child, effective)) {
                        throw new IllegalArgumentException("The move would leave an invalid ProArc child model.");
                    }
                }
            }
        }
        JSONArray ordered = new JSONArray();
        for (var entry : effective.entrySet()) {
            JSONObject node = entry.getValue();
            if (!existing.containsKey(entry.getKey())) {
                if ("volume".equals(node.optString("type")))
                    node.put("hierarchy", StructureRules.hierarchy(node, effective));
                node.put("mods", newMods(entry.getKey(), node.getString("title")));
                node.remove("title");
            }
            ordered.put(node);
        }
        metakat.put("elements", ordered);
    }

    private static void validateNew(JSONObject node) {
        if (!Set.of("id", "type", "parent_id", "title").containsAll(node.keySet())) {
            throw new IllegalArgumentException("New objects accept id, type, parent_id and title only.");
        }
        if (!NEW_TYPES.contains(node.optString("type")))
            throw new IllegalArgumentException("Unsupported new object model; pages cannot be created.");
        String id = node.getString("id");
        if (!UUID.fromString(id).toString().equals(id))
            throw new IllegalArgumentException("New object id must be a canonical UUID.");
        if (!(node.opt("title") instanceof String title) || title.isBlank())
            throw new IllegalArgumentException("A title is required for a new object.");
    }

    private static void validateExisting(JSONObject node, JSONObject original, Map<String, JSONObject> existing) {
        for (String key : node.keySet()) {
            if (Set.of("id", "parent_id").contains(key)) continue;
            if ("allowedChildren".equals(key)) {
                if (!new JSONArray(StructureRules.children(original, existing)).similar(node.get(key))) {
                    throw new IllegalArgumentException("allowedChildren cannot be changed.");
                }
            } else if ("canDelete".equals(key)) {
                boolean canDelete = !"page".equals(original.optString("type")) && !original.isNull("parent_id");
                if (!Boolean.valueOf(canDelete).equals(node.get(key)))
                    throw new IllegalArgumentException("canDelete cannot be changed.");
            } else if (!INFO_FIELDS.contains(key) || !original.has(key) || !java.util.Objects.equals(node.get(key), original.get(key))) {
                throw new IllegalArgumentException("Field cannot be changed through structure: " + key);
            }
        }
        if (original.isNull("parent_id") && !node.isNull("parent_id"))
            throw new IllegalArgumentException("Root objects cannot be moved under another object.");
    }

    private static String newMods(String id, String title) {
        try {
            String ns = "http://www.loc.gov/mods/v3";
            var document = ModsProvenance.parse("<mods xmlns='" + ns + "' version='3.8'/>");
            var info = document.createElementNS(ns, "titleInfo");
            var name = document.createElementNS(ns, "title");
            name.setTextContent(title.trim());
            info.appendChild(name);
            document.getDocumentElement().appendChild(info);
            var identifier = document.createElementNS(ns, "identifier");
            identifier.setAttribute("type", "uuid");
            identifier.setTextContent(id);
            document.getDocumentElement().appendChild(identifier);
            String xml = ModsProvenance.annotate(null, ModsProvenance.serialize(document));
            ModsValidator.validate(xml);
            return xml;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Cannot create MODS metadata: " + ex.getMessage(), ex);
        }
    }

    private static String revision(Map<String, JSONObject> nodes) {
        JSONArray signature = new JSONArray();
        for (JSONObject node : nodes.values()) {
            signature.put(new JSONArray().put(node.getString("id")).put(node.optString("type"))
                    .put(node.optString("parent_id", "")).put(node.optString("hierarchy", "")));
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signature.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Map<String, JSONObject> index(JSONArray elements) {
        Map<String, JSONObject> result = new LinkedHashMap<>();
        for (Object item : elements) {
            if (!(item instanceof JSONObject node))
                throw new IllegalArgumentException("Each element must be an object.");
            String id = id(node.opt("id"));
            if (result.putIfAbsent(id, node) != null) throw new IllegalArgumentException("Duplicate element: " + id);
        }
        return result;
    }

    private static JSONArray elements(JSONObject json) {
        JSONArray elements = json.optJSONArray("elements");
        if (elements == null) throw new IllegalArgumentException("elements must be an array.");
        return elements;
    }

    private static String id(Object value) {
        if (!(value instanceof String text) || text.isBlank())
            throw new IllegalArgumentException("Element IDs must be non-empty strings.");
        return text;
    }
}
