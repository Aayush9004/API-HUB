package dev.apihub.subscription;

import dev.apihub.account.Identity;
import dev.apihub.gateway.Limits;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/consumer/subscriptions")
class SubscriptionController {
    record Order(@NotNull @Positive Long planId, boolean confirmSimulatedPayment) {}

    private final JdbcTemplate db;
    private final Identity identity;
    private final Limits limits;

    SubscriptionController(JdbcTemplate db, Identity identity, Limits limits) {
        this.db = db;
        this.identity = identity;
        this.limits = limits;
    }

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    void subscribe(Authentication auth, @Valid @RequestBody Order order) {
        long consumer = consumer(auth);
        int inserted = db.update("""
                INSERT INTO subscriptions(consumer_id, api_id, plan_id, payment)
                SELECT ?, p.api_id, p.id, IF(p.price_paise=0, 'FREE', 'SIMULATED')
                FROM plans p JOIN listings l ON l.id=p.api_id JOIN accounts a ON a.id=l.provider_id
                WHERE p.id=? AND l.published AND a.active AND (p.price_paise=0 OR ?)
                """, consumer, order.planId(), order.confirmSimulatedPayment());
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an available plan and confirm simulated payment if required");
        }
    }

    @GetMapping
    List<Map<String, Object>> mine(Authentication auth) {
        return db.queryForList("""
                SELECT s.id, s.active, l.name, l.slug, p.name AS plan, p.monthly_quota, p.per_minute, s.payment,
                       (SELECT COUNT(*) FROM usage_events u WHERE u.subscription_id=s.id) AS requests
                FROM subscriptions s JOIN listings l ON l.id=s.api_id JOIN plans p ON p.id=s.plan_id
                WHERE s.consumer_id=? ORDER BY s.id DESC
                """, consumer(auth));
    }

    @GetMapping("/{id}")
    Map<String, Object> details(Authentication auth, @PathVariable long id) {
        Map<String, Object> result = owned(auth, id);
        Integer quota = ((Number) result.get("monthly_quota")).intValue();
        try {
            result.put("remaining_quota", limits.remaining(id, quota));
        } catch (DataAccessException error) {
            result.put("remaining_quota", null);
        }
        result.put("gateway_path", "/gateway/" + result.get("slug"));
        result.put("endpoints", db.queryForList(
                "SELECT method, path FROM endpoints WHERE api_id=? ORDER BY id", result.get("api_id")));
        return result;
    }

    @GetMapping("/{id}/keys")
    List<Map<String, Object>> keys(Authentication auth, @PathVariable long id) {
        owned(auth, id);
        return db.queryForList("""
                SELECT id, display_prefix, created_at, revoked_at FROM api_keys WHERE subscription_id=? ORDER BY id DESC
                """, id);
    }

    @PostMapping("/{id}/keys")
    ResponseEntity<?> issue(Authentication auth, @PathVariable long id) {
        long consumer = consumer(auth);
        String key = ApiKeys.generate();
        String prefix = key.substring(0, 16);
        int created = db.update("""
                INSERT INTO api_keys(subscription_id, key_hash, display_prefix, created_at)
                SELECT id, ?, ?, CURRENT_TIMESTAMP(6) FROM subscriptions WHERE id=? AND consumer_id=? AND active
                """, ApiKeys.hash(key), prefix, id, consumer);
        if (created != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active subscription unavailable");
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(Map.of("key", key, "displayPrefix", prefix));
    }

    @DeleteMapping("/{id}/keys/{keyId}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(Authentication auth, @PathVariable long id, @PathVariable long keyId) {
        owned(auth, id);
        db.update("""
                UPDATE api_keys SET revoked_at=CURRENT_TIMESTAMP(6)
                WHERE id=? AND subscription_id=? AND revoked_at IS NULL
                """, keyId, id);
    }

    @GetMapping("/{id}/usage")
    List<Map<String, Object>> usage(Authentication auth, @PathVariable long id) {
        owned(auth, id);
        return db.queryForList("""
                SELECT u.status, u.occurred_at, u.upstream_ms, e.method, e.path
                FROM usage_events u JOIN endpoints e ON e.id=u.endpoint_id
                WHERE u.subscription_id=? ORDER BY u.id DESC LIMIT 50
                """, id);
    }

    private Map<String, Object> owned(Authentication auth, long id) {
        return db.queryForList("""
                SELECT s.id, s.api_id, s.active, l.slug, l.name, p.name AS plan, p.monthly_quota, p.per_minute, s.payment
                FROM subscriptions s JOIN plans p ON p.id=s.plan_id JOIN listings l ON l.id=s.api_id
                WHERE s.id=? AND s.consumer_id=?
                """, id, consumer(auth)).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subscription unavailable"));
    }

    private long consumer(Authentication auth) {
        return identity.require(auth, "CONSUMER").id();
    }
}
