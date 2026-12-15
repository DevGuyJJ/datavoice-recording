package com.datavoice.security;

import com.datavoice.config.BootstrapProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the initial admin/analyst users from environment configuration, BCrypt-hashed.
 * No credentials are committed to the repository; a blank password skips that user.
 */
@Component
public class UserBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(UserBootstrap.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final BootstrapProperties props;

    public UserBootstrap(JdbcTemplate jdbc, PasswordEncoder encoder, BootstrapProperties props) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        create(props.adminUsername(), props.adminPassword(), "ADMIN");
        create(props.analystUsername(), props.analystPassword(), "ANALYST");
    }

    private void create(String username, String password, String role) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            log.warn("No bootstrap password configured for role {}; user not created", role);
            return;
        }
        int inserted = jdbc.update("INSERT INTO app_user(username, password_hash, role) VALUES (?, ?, ?) "
                + "ON CONFLICT (username) DO NOTHING", username, encoder.encode(password), role);
        if (inserted == 1) {
            log.info("Created {} user '{}'", role, username);
        }
    }
}
