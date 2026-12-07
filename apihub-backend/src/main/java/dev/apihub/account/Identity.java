package dev.apihub.account;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Identity {
    private final Accounts accounts;

    public Identity(Accounts accounts) {
        this.accounts = accounts;
    }

    public Account require(Authentication auth, String role) {
        return accounts.findByEmail(auth.getName())
                .filter(account -> account.active() && account.role().equals(role))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied"));
    }
}
