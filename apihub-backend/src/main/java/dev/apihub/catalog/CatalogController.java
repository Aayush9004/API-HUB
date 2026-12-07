package dev.apihub.catalog;

import dev.apihub.account.Identity;
import dev.apihub.gateway.Upstreams;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class CatalogController {
    record Listing(@NotBlank @Size(max = 120) String name,
                   @NotBlank @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") @Size(max = 80) String slug,
                   @NotBlank @Size(max = 2000) String description,
                   @NotBlank @Size(max = 512) String origin,
                   @NotNull @Size(max = 12000) String documentation) {}
    record Endpoint(@NotBlank @Pattern(regexp = "GET|HEAD|POST|PUT|PATCH|DELETE|OPTIONS") String method,
                    @NotBlank @Pattern(regexp = "/[a-zA-Z0-9_-]+(?:/[a-zA-Z0-9_-]+)*") @Size(max = 255) String path,
                    @NotNull @Size(max = 12000) String parameters,
                    @NotNull @Size(max = 12000) String sampleRequest,
                    @NotNull @Size(max = 12000) String sampleResponse) {}
    record Plan(@NotBlank @Size(max = 80) String name, @NotNull @Positive Integer monthlyQuota,
                @NotNull @Positive Integer perMinute, @PositiveOrZero Integer pricePaise) {}
    record Publication(@NotNull Boolean published) {}
    record Details(Map<String, Object> listing, List<Map<String, Object>> endpoints, List<Map<String, Object>> plans) {}

    private final JdbcTemplate db;
    private final Identity identity;
    private final Upstreams upstreams;

    CatalogController(JdbcTemplate db, Identity identity, Upstreams upstreams) {
        this.db = db;
        this.identity = identity;
        this.upstreams = upstreams;
    }

    @GetMapping("/catalog")
    List<Map<String, Object>> search(@RequestParam(defaultValue = "") @Size(max = 200) String q) {
        return db.queryForList("""
                SELECT l.id, l.slug, l.name, l.description FROM listings l JOIN accounts a ON a.id = l.provider_id
                WHERE l.published AND a.active AND (LOCATE(?, l.name) > 0 OR LOCATE(?, l.description) > 0)
                ORDER BY l.name LIMIT 100
                """, q, q);
    }

    @GetMapping("/catalog/{slug}")
    Details publicDetails(@PathVariable String slug) {
        var listing = first(db.queryForList("""
                SELECT l.id, l.slug, l.name, l.description, l.documentation
                FROM listings l JOIN accounts a ON a.id = l.provider_id WHERE l.slug = ? AND l.published AND a.active
                """, slug));
        return details(listing);
    }

    @GetMapping("/provider/listings")
    List<Map<String, Object>> mine(Authentication auth) {
        return db.queryForList("""
                SELECT l.id, l.slug, l.name, l.description, l.published,
                  (SELECT COUNT(*) FROM subscriptions s WHERE s.api_id = l.id AND s.active) AS subscribers,
                  (SELECT COUNT(*) FROM usage_events u WHERE u.api_id = l.id) AS requests
                FROM listings l WHERE l.provider_id = ? ORDER BY l.id DESC
                """, provider(auth));
    }

    @GetMapping("/provider/listings/{id}")
    Details privateDetails(Authentication auth, @PathVariable long id) {
        return details(owned(auth, id));
    }

    @PostMapping("/provider/listings") @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> create(Authentication auth, @Valid @RequestBody Listing listing) {
        return insert(provider(auth), listing);
    }

    @PutMapping("/provider/listings/{id}")
    void edit(Authentication auth, @PathVariable long id, @Valid @RequestBody Listing listing) {
        owned(auth, id);
        db.update("""
                UPDATE listings SET name=?, slug=?, description=?, origin=?, documentation=? WHERE id=?
                """, listing.name(), listing.slug(), listing.description(), upstreams.validateOrigin(listing.origin()),
                listing.documentation(), id);
    }

    @PatchMapping("/provider/listings/{id}/publication")
    void publish(Authentication auth, @PathVariable long id, @Valid @RequestBody Publication state) {
        owned(auth, id);
        if (state.published() && (endpoints(id).isEmpty() || plans(id).isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add an endpoint and a plan before publishing");
        }
        db.update("UPDATE listings SET published=? WHERE id=?", state.published(), id);
    }

    @PostMapping("/provider/listings/{id}/endpoints") @ResponseStatus(HttpStatus.CREATED)
    void addEndpoint(Authentication auth, @PathVariable long id, @Valid @RequestBody Endpoint endpoint) {
        owned(auth, id);
        insertEndpoint(id, endpoint);
    }

    @PostMapping("/provider/listings/{id}/plans") @ResponseStatus(HttpStatus.CREATED)
    void addPlan(Authentication auth, @PathVariable long id, @Valid @RequestBody Plan plan) {
        owned(auth, id);
        insertPlan(id, plan);
    }

    @GetMapping("/provider/listings/{id}/usage")
    List<Map<String, Object>> usage(Authentication auth, @PathVariable long id) {
        owned(auth, id);
        return db.queryForList("""
                SELECT u.status, u.occurred_at, u.upstream_ms, e.method, e.path
                FROM usage_events u JOIN endpoints e ON e.id=u.endpoint_id
                WHERE u.api_id=? ORDER BY u.id DESC LIMIT 50
                """, id);
    }

    @GetMapping("/provider/weather-demo")
    Map<String, Boolean> demoAvailability(Authentication auth) {
        provider(auth);
        return Map.of("enabled", !upstreams.demoOrigin().isBlank());
    }

    @Transactional
    @PostMapping("/provider/weather-demo") @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> demo(Authentication auth) {
        String origin = upstreams.demoOrigin();
        if (origin.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Enable the Weather demo with DEMO_ORIGIN");
        }
        var listing = insert(provider(auth), new Listing("Weather API", "weather", "Fixed sample weather conditions.",
                origin, "Call GET /current with an optional city query parameter."));
        long id = ((Number) listing.get("id")).longValue();
        insertEndpoint(id, new Endpoint("GET", "/current", "city (query, optional, defaults to Mumbai)",
                "GET /current?city=Mumbai", "{\"city\":\"Mumbai\",\"temperatureC\":29,\"conditions\":\"Partly cloudy\"}"));
        insertPlan(id, new Plan("Free", 1000, 10, 0));
        insertPlan(id, new Plan("Basic", 10000, 60, 29900));
        insertPlan(id, new Plan("Pro", 100000, 300, 99900));
        return listing;
    }

    private Map<String, Object> insert(long provider, Listing listing) {
        db.update("""
                INSERT INTO listings(provider_id, slug, name, description, origin, documentation)
                VALUES (?, ?, ?, ?, ?, ?)
                """, provider, listing.slug(), listing.name(), listing.description(),
                upstreams.validateOrigin(listing.origin()), listing.documentation());
        return first(db.queryForList("SELECT id, slug FROM listings WHERE slug=?", listing.slug()));
    }

    private void insertEndpoint(long id, Endpoint endpoint) {
        db.update("""
                INSERT INTO endpoints(api_id, method, path, parameters, sample_request, sample_response)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, endpoint.method(), endpoint.path(), endpoint.parameters(), endpoint.sampleRequest(),
                endpoint.sampleResponse());
    }

    private void insertPlan(long id, Plan plan) {
        db.update("INSERT INTO plans(api_id, name, monthly_quota, per_minute, price_paise) VALUES (?, ?, ?, ?, ?)",
                id, plan.name(), plan.monthlyQuota(), plan.perMinute(), plan.pricePaise() == null ? 0 : plan.pricePaise());
    }

    private long provider(Authentication auth) {
        return identity.require(auth, "PROVIDER").id();
    }

    private Map<String, Object> owned(Authentication auth, long id) {
        return first(db.queryForList("SELECT * FROM listings WHERE id=? AND provider_id=?", id, provider(auth)));
    }

    private Details details(Map<String, Object> listing) {
        long id = ((Number) listing.get("id")).longValue();
        return new Details(listing, endpoints(id), plans(id));
    }

    private List<Map<String, Object>> plans(long id) {
        return db.queryForList(
                "SELECT id, name, monthly_quota, per_minute, price_paise FROM plans WHERE api_id=? ORDER BY id", id);
    }

    private List<Map<String, Object>> endpoints(long id) {
        return db.queryForList(
                "SELECT id, method, path, parameters, sample_request, sample_response FROM endpoints WHERE api_id=? ORDER BY id",
                id);
    }

    private static Map<String, Object> first(List<Map<String, Object>> rows) {
        return rows.stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Listing unavailable"));
    }
}
