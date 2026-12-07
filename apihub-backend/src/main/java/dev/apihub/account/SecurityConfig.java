package dev.apihub.account;

import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

@Configuration
class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(Accounts accounts) {
        return email -> accounts.findByEmail(email)
                .map(account -> User.withUsername(account.email()).password(account.passwordHash())
                        .roles(account.role()).disabled(!account.active()).build())
                .orElseThrow(() -> new UsernameNotFoundException("Account unavailable"));
    }

    @Bean
    HttpSessionSecurityContextRepository sessionRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean @Order(1)
    SecurityFilterChain gatewaySecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher("/gateway/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean @Order(2)
    SecurityFilterChain dashboardSecurity(HttpSecurity http, HttpSessionSecurityContextRepository sessions)
            throws Exception {
        return http.securityContext(context -> context.securityContextRepository(sessions))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, exception) ->
                        response.sendError(401)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/csrf", "/api/auth/signup", "/api/auth/login",
                                "/api/catalog/**", "/actuator/health", "/actuator/health/liveness",
                                "/actuator/health/readiness", "/error").permitAll()
                        .requestMatchers("/api/provider/**").hasRole("PROVIDER")
                        .requestMatchers("/api/consumer/**").hasRole("CONSUMER")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)))
                .build();
    }
}
