package com.truholdem.service;

import com.truholdem.dto.UserProfileDto;
import com.truholdem.dto.UserRegistrationDto;
import com.truholdem.dto.UserUpdateDto;
import com.truholdem.exception.ResourceNotFoundException;
import com.truholdem.exception.UserAlreadyExistsException;
import com.truholdem.mapper.UserMapper;
import com.truholdem.model.Role;
import com.truholdem.model.User;
import com.truholdem.repository.RoleRepository;
import com.truholdem.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class UserService implements UserDetailsService {

    private static final Logger logger = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;

    public UserService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       PasswordEncoder passwordEncoder,
                       UserMapper userMapper) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.userMapper = userMapper;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String usernameOrEmail) throws UsernameNotFoundException {
        return userRepository.findByUsername(usernameOrEmail)
                .or(() -> userRepository.findByEmail(usernameOrEmail))
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + usernameOrEmail));
    }

    public User createUser(UserRegistrationDto registration) {
        if (userRepository.existsByUsername(registration.getUsername())) {
            throw new UserAlreadyExistsException("Username already exists: " + registration.getUsername());
        }
        if (userRepository.existsByEmail(registration.getEmail())) {
            throw new UserAlreadyExistsException("Email already exists: " + registration.getEmail());
        }

        User user = new User();
        user.setUsername(registration.getUsername());
        user.setEmail(registration.getEmail());
        user.setPasswordHash(passwordEncoder.encode(registration.getPassword()));
        user.setFirstName(registration.getFirstName());
        user.setLastName(registration.getLastName());
        user.addRole(requireRole("USER"));

        User saved = userRepository.save(user);
        logger.info("Created user {}", saved.getId());
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<User> findByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    public UserProfileDto updateProfile(UUID userId, UserUpdateDto update) {
        User user = requireUser(userId);
        if (update.getFirstName() != null) {
            user.setFirstName(update.getFirstName());
        }
        if (update.getLastName() != null) {
            user.setLastName(update.getLastName());
        }
        if (update.getEmail() != null && !update.getEmail().equals(user.getEmail())) {
            if (userRepository.existsByEmail(update.getEmail())) {
                throw new UserAlreadyExistsException("Email already exists: " + update.getEmail());
            }
            user.setEmail(update.getEmail());
            user.setEmailVerified(false);
        }
        if (update.getAvatarUrl() != null) {
            user.setAvatarUrl(update.getAvatarUrl());
        }
        return userMapper.toProfileDto(userRepository.save(user));
    }

    public void deactivateUser(UUID userId) {
        setActive(userId, false);
    }

    public void activateUser(UUID userId) {
        setActive(userId, true);
    }

    private void setActive(UUID userId, boolean active) {
        User user = requireUser(userId);
        user.setActive(active);
        userRepository.save(user);
        logger.info("User {} is now {}", userId, active ? "active" : "inactive");
    }

    public void updateLastLogin(User user) {
        user.setLastLogin(Instant.now());
        userRepository.save(user);
    }

    public void addRoleToUser(UUID userId, String roleName) {
        User user = requireUser(userId);
        user.addRole(requireRole(roleName));
        userRepository.save(user);
        logger.info("User {} got the role {}", userId, roleName);
    }

    public void removeRoleFromUser(UUID userId, String roleName) {
        User user = requireUser(userId);
        user.removeRole(requireRole(roleName));
        userRepository.save(user);
        logger.info("User {} lost the role {}", userId, roleName);
    }

    public void changePassword(User user, String newPassword) {
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        logger.info("User {} changed the password", user.getId());
    }

    @Transactional(readOnly = true)
    public UserProfileDto getUserProfile(UUID userId) {
        return userMapper.toProfileDto(requireUser(userId));
    }

    @Transactional(readOnly = true)
    public List<UserProfileDto> findActiveUsers() {
        return userMapper.toProfileDtos(userRepository.findByIsActiveTrue());
    }

    @Transactional(readOnly = true)
    public List<UserProfileDto> findUsersLoggedInSince(Instant since) {
        return userMapper.toProfileDtos(userRepository.findByLastLoginGreaterThanEqual(since));
    }

    @Transactional(readOnly = true)
    public long countUsersCreatedSince(Instant since) {
        return userRepository.countByCreatedAtGreaterThanEqual(since);
    }

    private User requireUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + userId));
    }

    private Role requireRole(String roleName) {
        return roleRepository.findByName(roleName)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + roleName));
    }
}
