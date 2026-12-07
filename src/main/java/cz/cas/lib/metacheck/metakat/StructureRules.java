package cz.cas.lib.metacheck.metakat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/**
 * MetaKat subset of ProArc client ModelTemplate.relations (NDK models).
 */
final class StructureRules {
    private StructureRules() {
    }

    static List<String> children(JSONObject node, Map<String, JSONObject> nodes) {
        return switch (node.optString("type")) {
            case "title" -> switch (hierarchy(node, nodes)) {
                case "periodical", "multipart" -> List.of("volume");
                default -> List.of("supplement", "chapter", "page");
            };
            case "volume" -> "periodical".equals(hierarchy(node, nodes))
                    ? List.of("issue", "supplement") : List.of("supplement", "chapter", "page");
            case "issue" -> List.of("supplement", "article", "page");
            case "supplement" -> "periodical".equals(hierarchy(node, nodes))
                    ? List.of("article", "page") : List.of("chapter", "page");
            default -> List.of();
        };
    }

    static boolean accepts(JSONObject parent, JSONObject child, Map<String, JSONObject> nodes) {
        if (parent == null || !children(parent, nodes).contains(child.optString("type"))) return false;
        if ("title".equals(parent.optString("type")) && "volume".equals(child.optString("type"))) {
            return "periodical".equals(hierarchy(parent, nodes)) == "periodical".equals(hierarchy(child, nodes));
        }
        return true;
    }

    static String hierarchy(JSONObject node, Map<String, JSONObject> nodes) {
        var seen = new HashSet<String>();
        JSONObject current = node;
        while (current != null && seen.add(current.getString("id"))) {
            String hierarchy = current.optString("hierarchy", "");
            if (!hierarchy.isBlank()) return hierarchy;
            if ("issue".equals(current.optString("type"))) return "periodical";
            current = nodes.get(current.optString("parent_id", ""));
        }
        String id = node.getString("id");
        if (nodes.values().stream().anyMatch(child -> id.equals(child.optString("parent_id"))
                && "issue".equals(child.optString("type")))) return "periodical";
        if ("title".equals(node.optString("type")) && nodes.values().stream().anyMatch(child ->
                id.equals(child.optString("parent_id")) && "volume".equals(child.optString("type"))))
            return "multipart";
        return "monograph";
    }
}
