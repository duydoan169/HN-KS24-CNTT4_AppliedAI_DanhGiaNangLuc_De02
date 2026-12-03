package vn.rikkei.libra.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Turns the raw model text into suggestions, or empty if the shape is wrong. */
@Component
public class LlmOutputParser {

    public record Suggestion(long bookId, String reason) {
    }

    private final ObjectMapper om;

    public LlmOutputParser(ObjectMapper om) {
        this.om = om;
    }

    /**
     * Accepts plain JSON, JSON inside a markdown fence, or JSON surrounded by extra text:
     * parsing starts at the first '{' and anything after the first JSON object is ignored.
     * Returns empty when there is no object with a "recommendations" array.
     * Elements without a usable bookId are skipped.
     */
    public Optional<List<Suggestion>> parse(String content) {
        if (content == null) {
            return Optional.empty();
        }
        int start = content.indexOf('{');
        if (start < 0) {
            return Optional.empty();
        }
        JsonNode root;
        try {
            root = om.readTree(content.substring(start));
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
        JsonNode array = root.path("recommendations");
        if (!array.isArray()) {
            return Optional.empty();
        }
        List<Suggestion> result = new ArrayList<>();
        for (JsonNode node : array) {
            if (!node.isObject()) {
                continue;
            }
            Long id = readId(node.path("bookId"));
            if (id == null) {
                continue;
            }
            JsonNode reason = node.path("reason");
            result.add(new Suggestion(id, reason.isTextual() ? reason.asText().trim() : ""));
        }
        return Optional.of(result);
    }

    /** Accepts 2 or "2"; rejects everything else (null, 2.5, objects...). */
    private static Long readId(JsonNode n) {
        if (n.isIntegralNumber() && n.canConvertToLong()) {
            return n.asLong();
        }
        if (n.isTextual()) {
            try {
                return Long.parseLong(n.asText().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}