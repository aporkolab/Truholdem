package com.truholdem.service;

import com.truholdem.model.OAuthProvider;
import com.truholdem.model.Role;
import com.truholdem.model.User;
import com.truholdem.repository.RoleRepository;
import com.truholdem.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Finds or creates the local account that belongs to a Google or GitHub identity.
 */
@Service
public class OAuthAccountService {

    private static final Logger logger = LoggerFactory.getLogger(OAuthAccountService.class);
    private static final int MAX_NAME_LENGTH = 50;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;

    public OAuthAccountService(UserRepository userRepository, RoleRepository roleRepository) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
    }

    /**
     * @return the account, or empty when another account already uses this e-mail address and it is
     * not proven that both belong to the same person
     */
    @Transactional
    public Optional<User> findOrCreateAccount(OAuthProvider provider, Map<String, Object> attributes) {
        Profile profile = Profile.of(provider, attributes);

        Optional<User> known = userRepository.findByOauthProviderAndOauthId(provider, profile.id());
        if (known.isPresent()) {
            known.get().setAvatarUrl(profile.avatarUrl());
            return known;
        }

        Optional<User> sameEmail = userRepository.findByEmail(profile.email());
        if (sameEmail.isPresent()) {
            return link(sameEmail.get(), profile);
        }
        return Optional.of(create(profile));
    }

    /**
     * Both sides have to be verified: otherwise whoever registers first with somebody else's address
     * would share the account with its real owner.
     */
    private Optional<User> link(User user, Profile profile) {
        if (!profile.emailVerified() || !user.isEmailVerified() || user.isOAuthUser()) {
            logger.warn("{} login refused: user {} already has this e-mail address", profile.provider(), user.getId());
            return Optional.empty();
        }
        user.setOauthProvider(profile.provider());
        user.setOauthId(profile.id());
        if (user.getAvatarUrl() == null) {
            user.setAvatarUrl(profile.avatarUrl());
        }
        logger.info("Linked {} to user {}", profile.provider(), user.getId());
        return Optional.of(user);
    }

    private User create(Profile profile) {
        Role userRole = roleRepository.findByName("USER")
                .orElseThrow(() -> new IllegalStateException("Default USER role not found"));

        User user = new User();
        user.setOauthProvider(profile.provider());
        user.setOauthId(profile.id());
        user.setEmail(profile.email());
        user.setEmailVerified(profile.emailVerified());
        user.setUsername(uniqueUsername(profile));
        user.setAvatarUrl(profile.avatarUrl());
        user.setPasswordHash(""); // matches no password
        setNames(user, profile.name());
        user.addRole(userRole);

        User saved = userRepository.save(user);
        logger.info("Created user {} for a {} login", saved.getId(), profile.provider());
        return saved;
    }

    private static void setNames(User user, String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return;
        }
        String[] parts = fullName.strip().split("\\s+", 2);
        user.setFirstName(truncate(parts[0]));
        if (parts.length > 1) {
            user.setLastName(truncate(parts[1]));
        }
    }

    private static String truncate(String name) {
        return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }

    private String uniqueUsername(Profile profile) {
        String prefix = profile.provider().name().toLowerCase(Locale.ROOT) + "_";
        String base = profile.name() == null
                ? prefix + "user"
                : profile.name().replaceAll("[^a-zA-Z0-9]", "").toLowerCase(Locale.ROOT);
        if (base.length() < 3) {
            base = prefix + base;
        }
        if (base.length() > 40) {
            base = base.substring(0, 40);
        }

        String username = base;
        for (int suffix = 1; userRepository.existsByUsername(username); suffix++) {
            username = base + suffix;
        }
        return username;
    }

    /** The part of the provider's answer this application uses. */
    private record Profile(OAuthProvider provider, String id, String email, boolean emailVerified,
                           String name, String avatarUrl) {

        static Profile of(OAuthProvider provider, Map<String, Object> attributes) {
            return switch (provider) {
                case GOOGLE -> new Profile(provider,
                        required(attributes, "sub"),
                        required(attributes, "email"),
                        Boolean.parseBoolean(String.valueOf(attributes.get("email_verified"))),
                        text(attributes, "name"),
                        text(attributes, "picture"));
                case GITHUB -> {
                    String id = required(attributes, "id");
                    String login = required(attributes, "login");
                    String email = text(attributes, "email");
                    String name = text(attributes, "name");
                    yield new Profile(provider,
                            id,
                            // Private at GitHub: use the no-reply address GitHub itself assigns
                            email != null ? email : id + "+" + login + "@users.noreply.github.com",
                            false, // the profile doesn't tell whether the address is verified
                            name != null ? name : login,
                            text(attributes, "avatar_url"));
                }
            };
        }

        private static String required(Map<String, Object> attributes, String name) {
            String value = text(attributes, name);
            if (value == null) {
                throw new IllegalStateException("The identity provider sent no '" + name + "'");
            }
            return value;
        }

        private static String text(Map<String, Object> attributes, String name) {
            Object value = attributes.get(name);
            return value == null || value.toString().isBlank() ? null : value.toString();
        }
    }
}
