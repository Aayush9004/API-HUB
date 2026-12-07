package dev.apihub.account;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    record Signup(@NotBlank @Email @Size(max = 254) String email,
                  @NotBlank @Size(min = 12, max = 72) String password,
                  @NotBlank @Pattern(regexp = "PROVIDER|CONSUMER") String role) {}
    record Login(@NotBlank @Email @Size(max = 254) String email,
                 @NotBlank @Size(max = 72) String password) {}
    record Profile(String email, String role) {}

    private final Accounts accounts;
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final DaoAuthenticationProvider authentication;
    private final HttpSessionSecurityContextRepository sessions;

    AuthController(Accounts accounts, JdbcTemplate db, PasswordEncoder passwords, UserDetailsService users,
                   HttpSessionSecurityContextRepository sessions) {
        this.accounts = accounts;
        this.db = db;
        this.passwords = passwords;
        this.sessions = sessions;
        authentication = new DaoAuthenticationProvider();
        authentication.setUserDetailsService(users);
        authentication.setPasswordEncoder(passwords);
    }

    @GetMapping("/csrf")
    ResponseEntity<?> csrf(CsrfToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("token", token.getToken()));
    }

    @PostMapping("/signup") @ResponseStatus(HttpStatus.CREATED)
    void signup(@Valid @RequestBody Signup input) {
        create(input.email(), input.password(), input.role());
    }

    @PostMapping("/login")
    Profile login(@Valid @RequestBody Login input, HttpServletRequest request, HttpServletResponse response) {
        checkPasswordSize(input.password());
        try {
            Authentication user = authentication.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(normalize(input.email()), input.password()));
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(user);
            request.getSession();
            request.changeSessionId();
            SecurityContextHolder.setContext(context);
            sessions.saveContext(context, request, response);
            return profile(user);
        } catch (AuthenticationException error) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials or suspended account");
        }
    }

    @GetMapping("/me")
    Profile profile(Authentication user) {
        return accounts.findByEmail(user.getName()).filter(Account::active)
                .map(account -> new Profile(account.email(), account.role()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account unavailable"));
    }

    @Bean
    ApplicationRunner provisionAdmin(@Value("${apihub.admin-email}") String email,
                                     @Value("${apihub.admin-password}") String password) {
        return args -> {
            if (email.isBlank() && password.isBlank()) return;
            if (email.isBlank() || password.length() < 12) {
                throw new IllegalArgumentException("Set ADMIN_EMAIL and ADMIN_PASSWORD (minimum 12 characters)");
            }
            checkPasswordSize(password);
            db.update("""
                    INSERT INTO accounts(email, password_hash, role) VALUES (?, ?, 'ADMIN')
                    ON DUPLICATE KEY UPDATE id = id
                    """, normalize(email), passwords.encode(password));
            if (!accounts.findByEmail(normalize(email)).orElseThrow().role().equals("ADMIN")) {
                throw new IllegalStateException("Configured administrator email belongs to an existing user");
            }
        };
    }

    private void create(String email, String password, String role) {
        checkPasswordSize(password);
        db.update("INSERT INTO accounts(email, password_hash, role) VALUES (?, ?, ?)",
                normalize(email), passwords.encode(password), role);
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static void checkPasswordSize(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password exceeds 72 UTF-8 bytes");
        }
    }
}
