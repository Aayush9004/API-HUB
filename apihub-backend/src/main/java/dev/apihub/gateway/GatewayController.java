package dev.apihub.gateway;

import dev.apihub.subscription.ApiKeys;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class GatewayController {
    private static final int REQUEST_BYTES = 1024 * 1024;
    private static final int RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final Set<String> REQUEST_HEADERS = Set.of("accept", "accept-language", "content-type", "content-encoding",
            "if-none-match", "if-modified-since", "range");
    private static final Set<String> RESPONSE_HEADERS = Set.of("content-type", "content-encoding", "content-language",
            "etag", "last-modified", "content-range", "accept-ranges", "retry-after", "location");

    record Access(long subscription, long api, String slug, String origin, boolean active,
                  boolean published, int perMinute, int quota) {}

    private final JdbcTemplate db;
    private final Limits limits;
    private final Upstreams upstreams;
    private final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1);

    GatewayController(JdbcTemplate db, Limits limits, Upstreams upstreams) {
        this.db = db;
        this.limits = limits;
        this.upstreams = upstreams;
        deadlines.setRemoveOnCancelPolicy(true);
    }

    @PreDestroy
    void close() {
        deadlines.shutdownNow();
    }

    @RequestMapping({"/gateway/{slug}", "/gateway/{slug}/{*remainder}"})
    ResponseEntity<?> forward(@PathVariable String slug, HttpServletRequest request) {
        Access access = authenticate(request);
        if (!access.active() || !access.slug().equals(slug)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Subscription cannot access this API");
        }
        if (!access.published()) throw unavailable();
        String route = request.getContextPath() + "/gateway/" + slug;
        if (!request.getRequestURI().startsWith(route + "/")) throw unavailable();
        String path = request.getRequestURI().substring(route.length());
        List<Long> matches = db.queryForList(
                "SELECT id FROM endpoints WHERE api_id=? AND method=? AND path=?",
                Long.class, access.api(), request.getMethod(), path);
        if (matches.isEmpty()) throw unavailable();
        long endpoint = matches.get(0);

        String origin = upstreams.validateOrigin(access.origin());
        String query = request.getQueryString();
        URI target;
        byte[] body;
        try {
            target = URI.create(origin + path + (query == null ? "" : "?" + query.replace("#", "%23")));
            if (request.getContentLengthLong() > REQUEST_BYTES) {
                return record(access, endpoint, error(413, "Request exceeds 1 MiB"), 0);
            }
            body = request.getInputStream().readNBytes(REQUEST_BYTES + 1);
        } catch (IOException | IllegalArgumentException error) {
            return record(access, endpoint, error(400, "Invalid request"), 0);
        }
        if (body.length > REQUEST_BYTES) {
            return record(access, endpoint, error(413, "Request exceeds 1 MiB"), 0);
        }

        long retryAfter;
        try {
            retryAfter = limits.reserve(access.subscription(), access.perMinute(), access.quota());
        } catch (DataAccessException error) {
            return record(access, endpoint, error(503, "Request limits are unavailable"), 0);
        }
        if (retryAfter > 0) {
            return record(access, endpoint, ResponseEntity.status(429).header("Retry-After", Long.toString(retryAfter))
                    .body(Map.of("error", "Subscription limit reached")), 0);
        }

        long started = System.nanoTime();
        var outbound = new HttpUriRequestBase(request.getMethod(), target);
        Set<String> connectionHeaders = connectionTokens(Collections.list(request.getHeaders("Connection")));
        Collections.list(request.getHeaderNames()).forEach(name -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (REQUEST_HEADERS.contains(lower) && !connectionHeaders.contains(lower)) {
                Collections.list(request.getHeaders(name)).forEach(value -> outbound.addHeader(name, value));
            }
        });
        if (body.length > 0 || request.getContentLengthLong() == 0) {
            outbound.setEntity(new ByteArrayEntity(body, (ContentType) null));
        }

        ResponseEntity<?> response;
        var deadline = deadlines.schedule(outbound::cancel, 6, TimeUnit.SECONDS);
        try {
            response = upstreams.client().execute(outbound, upstream -> {
                byte[] bytes = upstream.getEntity() == null ? new byte[0]
                        : upstream.getEntity().getContent().readNBytes(RESPONSE_BYTES + 1);
                if (bytes.length > RESPONSE_BYTES) {
                    outbound.cancel();
                    return error(502, "Upstream response exceeds 4 MiB");
                }
                var headers = new HttpHeaders();
                Set<String> named = connectionTokens(Arrays.stream(upstream.getHeaders("Connection"))
                        .map(header -> header.getValue()).toList());
                for (var header : upstream.getHeaders()) {
                    String name = header.getName().toLowerCase(Locale.ROOT);
                    if (RESPONSE_HEADERS.contains(name) && !named.contains(name)) {
                        headers.add(name, header.getValue());
                    }
                }
                headers.setCacheControl("no-store");
                return ResponseEntity.status(upstream.getCode()).headers(headers).body(bytes);
            });
        } catch (IOException failure) {
            response = failure instanceof SocketTimeoutException || outbound.isCancelled()
                    ? error(504, "Upstream timed out") : error(502, "Upstream connection failed");
        } finally {
            deadline.cancel(false);
        }
        return record(access, endpoint, response, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
    }

    private Access authenticate(HttpServletRequest request) {
        String key = request.getHeader("X-API-Key");
        if (key == null || !key.matches("ah_live_[A-Za-z0-9_-]{43}")) throw unauthorized();
        return db.query("""
                SELECT s.id, l.id, l.slug, l.origin, s.active AND c.active AND owner.active AS allowed,
                       l.published, p.per_minute, p.monthly_quota
                FROM api_keys k JOIN subscriptions s ON s.id=k.subscription_id
                JOIN listings l ON l.id=s.api_id JOIN plans p ON p.id=s.plan_id
                JOIN accounts c ON c.id=s.consumer_id JOIN accounts owner ON owner.id=l.provider_id
                WHERE k.key_hash=? AND k.revoked_at IS NULL
                """, (row, index) -> new Access(row.getLong(1), row.getLong(2), row.getString(3), row.getString(4),
                row.getBoolean(5), row.getBoolean(6), row.getInt(7), row.getInt(8)), ApiKeys.hash(key))
                .stream().findFirst().orElseThrow(GatewayController::unauthorized);
    }

    private ResponseEntity<?> record(Access access, long endpoint, ResponseEntity<?> response, long duration) {
        db.update("""
                INSERT INTO usage_events(api_id, endpoint_id, subscription_id, status, occurred_at, upstream_ms)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP(6), ?)
                """, access.api(), endpoint, access.subscription(), response.getStatusCode().value(), duration);
        return response;
    }

    private static Set<String> connectionTokens(List<String> fields) {
        Set<String> tokens = new HashSet<>();
        fields.forEach(field -> Arrays.stream(field.split(","))
                .map(token -> token.strip().toLowerCase(Locale.ROOT)).forEach(tokens::add));
        return tokens;
    }

    private static ResponseEntity<?> error(int status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("error", message));
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing or invalid API key");
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Gateway route unavailable");
    }
}
