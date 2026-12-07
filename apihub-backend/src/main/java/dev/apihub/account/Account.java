package dev.apihub.account;

import jakarta.persistence.*;

@Entity
@Table(name = "accounts")
public class Account {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String email;
    private String passwordHash;
    private String role;
    private boolean active;

    protected Account() {}

    public Long id() { return id; }
    public String email() { return email; }
    public String passwordHash() { return passwordHash; }
    public String role() { return role; }
    public boolean active() { return active; }
}
