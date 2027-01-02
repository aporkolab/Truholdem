package com.truholdem.service;

import com.truholdem.dto.ChangePasswordRequestDto;
import com.truholdem.dto.JwtResponseDto;
import com.truholdem.dto.LoginRequestDto;
import com.truholdem.dto.MessageResponseDto;
import com.truholdem.dto.TokenRefreshRequestDto;
import com.truholdem.dto.UserRegistrationDto;
import com.truholdem.exception.InvalidCredentialsException;
import com.truholdem.exception.ResourceNotFoundException;
import com.truholdem.exception.TokenRefreshException;
import com.truholdem.model.RefreshToken;
import com.truholdem.model.Role;
import com.truholdem.model.User;
import com.truholdem.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AuthService {

    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);

    private final AuthenticationManager authenticationManager;
    private final UserService userService;
    private final RefreshTokenService refreshTokenService;
    private final JwtService jwtService;

    public AuthService(AuthenticationManager authenticationManager,
                       UserService userService,
                       RefreshTokenService refreshTokenService,
                       JwtService jwtService) {
        this.authenticationManager = authenticationManager;
        this.userService = userService;
        this.refreshTokenService = refreshTokenService;
        this.jwtService = jwtService;
    }

    public JwtResponseDto login(LoginRequestDto request) {
        User user = authenticate(request.getUsername(), request.getPassword(), "Invalid username or password");
        userService.updateLastLogin(user);
        logger.info("User {} logged in", user.getId());
        return tokensFor(user, refreshTokenService.createRefreshToken(user).getToken());
    }

    public MessageResponseDto register(UserRegistrationDto request) {
        userService.createUser(request);
        return new MessageResponseDto("User registered successfully!");
    }

    @Transactional(readOnly = true)
    public JwtResponseDto refreshToken(TokenRefreshRequestDto request) {
        User user = refreshTokenService.findByToken(request.getRefreshToken())
                .map(refreshTokenService::verifyExpiration)
                .map(RefreshToken::getUser)
                .filter(User::isEnabled)
                .orElseThrow(() -> new TokenRefreshException("The session has ended, please log in again"));
        return tokensFor(user, request.getRefreshToken());
    }

    /**
     * @param refreshToken the session to end, or null to end every session of the user
     */
    public MessageResponseDto logout(String username, String refreshToken) {
        if (refreshToken == null) {
            return logoutAllDevices(username);
        }
        refreshTokenService.deleteByToken(requireUser(username), refreshToken);
        return new MessageResponseDto("User logged out successfully!");
    }

    public MessageResponseDto logoutAllDevices(String username) {
        refreshTokenService.deleteByUser(requireUser(username));
        return new MessageResponseDto("User logged out from all devices!");
    }

    public MessageResponseDto changePassword(String username, ChangePasswordRequestDto request) {
        authenticate(username, request.getCurrentPassword(), "Current password is incorrect");
        User user = requireUser(username);
        userService.changePassword(user, request.getNewPassword());
        refreshTokenService.deleteByUser(user);
        return new MessageResponseDto("Password changed successfully! Please log in again.");
    }

    private User authenticate(String username, String password, String failureMessage) {
        try {
            return (User) authenticationManager
                    .authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, password))
                    .getPrincipal();
        } catch (AuthenticationException e) {
            logger.warn("Authentication failed: {}", e.getMessage());
            throw new InvalidCredentialsException(failureMessage);
        }
    }

    private User requireUser(String username) {
        return userService.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
    }

    private JwtResponseDto tokensFor(User user, String refreshToken) {
        Jwt accessToken = jwtService.createAccessToken(user);
        return new JwtResponseDto(
                accessToken.getTokenValue(),
                refreshToken,
                "Bearer",
                accessToken.getExpiresAt(),
                user.getUsername(),
                user.getEmail(),
                user.getRoles().stream().map(Role::getName).toList());
    }
}
