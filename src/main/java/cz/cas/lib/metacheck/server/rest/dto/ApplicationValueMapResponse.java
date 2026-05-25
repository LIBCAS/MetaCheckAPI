package cz.cas.lib.metacheck.server.rest.dto;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ApplicationValueMapResponse {
    public Map<String, List<String>> values;

    public ApplicationValueMapResponse() {
    }

    public static ApplicationValueMapResponse from(MetacheckConfiguration config) {
        ApplicationValueMapResponse response = new ApplicationValueMapResponse();
        response.values = new LinkedHashMap<>();
        response.values.put("batchState", enumNames(Batch.State.values()));
        response.values.put("elementInfoType", enumNames(ElementInfoType.values()));
        response.values.putAll(MetakatJsonParser.getMetakatEnumValues());
        return response;
    }

    private static <E extends Enum<E>> List<String> enumNames(E[] values) {
        return Arrays.stream(values)
                .map(Enum::name)
                .toList();
    }
}
