package dev.apihub.admin;

import dev.apihub.account.Identity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
class AdminController {
    record AccountState(@NotNull Boolean active) {}

    private final Identity identity;
    private final JdbcTemplate db;
    private final HealthEndpoint health;

    AdminController(Identity identity, JdbcTemplate db, HealthEndpoint health) {
        this.identity = identity;
        this.db = db;
        this.health = health;
    }

    @GetMapping("/users")
    List<Map<String, Object>> accounts(Authentication auth, @RequestParam(defaultValue = "0") long after) {
        identity.require(auth, "ADMIN");
        return db.queryForList("SELECT id, email, role, active FROM accounts WHERE id > ? ORDER BY id LIMIT 100", after);
    }

    @PatchMapping("/users/{id}")
    void account(Authentication auth, @PathVariable long id, @Valid @RequestBody AccountState state) {
        long admin = identity.require(auth, "ADMIN").id();
        if (admin == id && !state.active()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot suspend your own administrator account");
        }
        if (db.update("UPDATE accounts SET active=? WHERE id=?", state.active(), id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Account unavailable");
        }
    }

    @GetMapping("/listings")
    List<Map<String, Object>> listings(Authentication auth, @RequestParam(defaultValue = "0") long after) {
        identity.require(auth, "ADMIN");
        return db.queryForList("""
                SELECT l.id, l.slug, l.name, l.published, a.email AS provider
                FROM listings l JOIN accounts a ON a.id=l.provider_id WHERE l.id > ? ORDER BY l.id LIMIT 100
                """, after);
    }

    @DeleteMapping("/listings/{id}/publication") @ResponseStatus(HttpStatus.NO_CONTENT)
    void unpublish(Authentication auth, @PathVariable long id) {
        identity.require(auth, "ADMIN");
        if (db.update("UPDATE listings SET published=FALSE WHERE id=?", id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Listing unavailable");
        }
    }

    @GetMapping("/overview")
    Map<String, Object> overview(Authentication auth) {
        identity.require(auth, "ADMIN");
        return Map.of("health", health.health().getStatus().getCode(),
                "requests", db.queryForObject("SELECT COUNT(*) FROM usage_events", Long.class),
                "by_status", db.queryForList("SELECT status, COUNT(*) AS requests FROM usage_events GROUP BY status"));
    }
}
