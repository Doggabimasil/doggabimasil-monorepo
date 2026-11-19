package kr.doggabi.server.site;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reviewed public snapshot, bundled into the jar. Never contains user or playback data. */
@Component
public class PublicVisitingCatalog {
    private final Map<String, JsonNode> items = new LinkedHashMap<>();
    public PublicVisitingCatalog(JsonMapper mapper) throws IOException {
        try (var stream = new ClassPathResource("public-content/site-visiting-info-v1.json").getInputStream()) {
            JsonNode root = mapper.readTree(stream);
            if (root.path("schemaVersion").asInt() != 1) throw new IllegalStateException("Invalid visiting schema");
            for (JsonNode item : root.path("items")) {
                String id = item.path("siteId").asString();
                LocalDate.parse(item.path("checkedAt").asString());
                boolean[] months = new boolean[13];
                for (JsonNode season : item.path("seasons")) {
                    LocalTime.parse(season.path("open").asString());
                    LocalTime.parse(season.path("close").asString());
                    if (!season.path("lastEntry").isNull()) LocalTime.parse(season.path("lastEntry").asString());
                    for (JsonNode number : season.path("months")) {
                        int month = number.asInt();
                        if (month < 1 || month > 12 || months[month]) throw new IllegalStateException("Invalid visiting months");
                        months[month] = true;
                    }
                }
                for (int month = 1; month <= 12; month++) if (!months[month]) throw new IllegalStateException("Missing visiting month");
                for (String kind : new String[]{"hours", "fees"}) {
                    if (!item.path("sources").path(kind).path("url").asString().startsWith("https://"))
                        throw new IllegalStateException("Missing public source");
                }
                if (items.put(id, item) != null) throw new IllegalStateException("Duplicate visiting site");
            }
            if (!items.keySet().equals(Set.of("JEONGNEUNG", "UIREUNG", "SIMWOOJANG")))
                throw new IllegalStateException("Missing supported visiting sites");
        }
    }
    public JsonNode forSite(String siteId) { return items.get(siteId).deepCopy(); }
}
