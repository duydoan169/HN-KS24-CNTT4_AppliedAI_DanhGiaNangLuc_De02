package vn.rikkei.libra.ai;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** In-memory cache, 10 minutes by default. Set ai.cache-ttl-seconds=0 to disable. */
@Component
public class RecommendationCache {

    private static final int MAX_ENTRIES = 500;

    private record Entry(List<RecommendationResponse.Item> items, Instant expiresAt) {
    }

    private final Map<String, Entry> map = new ConcurrentHashMap<>();
    private final Duration ttl;

    public RecommendationCache(@Value("${ai.cache-ttl-seconds:600}") long ttlSeconds) {
        this.ttl = Duration.ofSeconds(Math.max(0, ttlSeconds));
    }

    /** Same query (case-insensitive, trimmed) and same limit share one entry. */
    public static String key(String query, int limit) {
        return limit + "|" + query.trim().toLowerCase(Locale.ROOT);
    }

    public Optional<List<RecommendationResponse.Item>> get(String key) {
        if (ttl.isZero()) {
            return Optional.empty();
        }
        Entry e = map.get(key);
        if (e == null) {
            return Optional.empty();
        }
        if (Instant.now().isAfter(e.expiresAt())) {
            map.remove(key, e);
            return Optional.empty();
        }
        return Optional.of(e.items());
    }

    public void put(String key, List<RecommendationResponse.Item> items) {
        if (ttl.isZero()) {
            return;
        }
        if (map.size() >= MAX_ENTRIES) { // keep memory bounded
            Instant now = Instant.now();
            map.values().removeIf(e -> now.isAfter(e.expiresAt()));
            if (map.size() >= MAX_ENTRIES) {
                map.clear();
            }
        }
        map.put(key, new Entry(List.copyOf(items), Instant.now().plus(ttl)));
    }

    public void clear() {
        map.clear();
    }
}