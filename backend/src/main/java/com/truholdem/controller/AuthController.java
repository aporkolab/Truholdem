package com.truholdem.controller;

import com.truholdem.config.OAuth2Config;
import com.truholdem.dto.*;
import com.truholdem.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;


@RestController
@RequestMapping("/auth")
@Tag(name = "Authentication", description = "User authentication, JWT token management, and session control")
public class AuthController {

    private final AuthService authService;
    private final OAuth2Config oAuth2Config;

    public AuthController(AuthService authService, OAuth2Config oAuth2Config) {
        this.authService = authService;
        this.oAuth2Config = oAuth2Config;
    }

    @PostMapping("/login")
    @Operation(
        summary = "User login",
        description = """
            Authenticate user with username/password and receive JWT tokens.
            
            **Returns:**
            - `accessToken`: Short-lived JWT for API authentication
            - `refreshToken`: Long-lived token for obtaining new access tokens
            - `tokenType`: Always "Bearer"
            """
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Login successful",
            content = @Content(schema = @Schema(implementation = JwtResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "401",
            description = "Invalid credentials",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<JwtResponseDto> login(@Valid @RequestBody LoginRequestDto loginRequest) {
        return ResponseEntity.ok(authService.login(loginRequest));
    }

    @PostMapping("/register")
    @Operation(
        summary = "User registration",
        description = """
            Register a new user account.
            
            **Requirements:**
            - Username: 3-50 characters without spaces and @, unique
            - Email: Valid email format, unique
            - Password: 8-72 characters
            """
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Registration successful",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "409",
            description = "User already exists",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "400",
            description = "Invalid input data",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<MessageResponseDto> register(@Valid @RequestBody UserRegistrationDto registrationRequest) {
        return ResponseEntity.ok(authService.register(registrationRequest));
    }

    @PostMapping("/refresh")
    @Operation(
        summary = "Refresh JWT token",
        description = "Exchange a valid refresh token for a new access token"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Token refreshed successfully",
            content = @Content(schema = @Schema(implementation = JwtResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "403",
            description = "Invalid or expired refresh token",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<JwtResponseDto> refreshToken(@Valid @RequestBody TokenRefreshRequestDto request) {
        return ResponseEntity.ok(authService.refreshToken(request));
    }

    @PostMapping("/logout")
    @Operation(
        summary = "User logout",
        description = "Ends the session of the refresh token in the body, or every session of the user without a body"
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Logout successful",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "401",
            description = "User not authenticated",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<MessageResponseDto> logout(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestBody(required = false) LogoutRequest request) {
        if (userDetails == null) {
            return ResponseEntity.status(401).body(new MessageResponseDto("User not authenticated"));
        }
        String refreshToken = request == null ? null : request.refreshToken();
        return ResponseEntity.ok(authService.logout(userDetails.getUsername(), refreshToken));
    }

    @PostMapping("/logout-all")
    @Operation(
        summary = "Logout from all devices",
        description = "Invalidate all refresh tokens for the user, logging out from all devices"
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Logout from all devices successful",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "401",
            description = "User not authenticated",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<MessageResponseDto> logoutAllDevices(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(authService.logoutAllDevices(userDetails.getUsername()));
    }

    @PostMapping("/change-password")
    @Operation(
        summary = "Change password",
        description = "Change the current user's password. Requires current password for verification."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Password changed successfully",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "401",
            description = "Invalid current password",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "400",
            description = "Invalid input data",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<MessageResponseDto> changePassword(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody ChangePasswordRequestDto request) {
        return ResponseEntity.ok(authService.changePassword(userDetails.getUsername(), request));
    }

    @GetMapping("/validate")
    @Operation(
        summary = "Validate JWT token",
        description = "Check if the current JWT token is valid and not expired"
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Token is valid",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "401",
            description = "Token is invalid or expired",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<MessageResponseDto> validateToken(@AuthenticationPrincipal UserDetails userDetails) {
        if (userDetails == null) {
            return ResponseEntity.status(401).body(new MessageResponseDto("Token is invalid or expired"));
        }
        return ResponseEntity.ok(new MessageResponseDto("Token is valid"));
    }

    @GetMapping("/oauth2/providers")
    @Operation(
        summary = "Get available OAuth2 providers",
        description = "Returns which OAuth2 providers (Google, GitHub) are configured and available"
    )
    @ApiResponse(
        responseCode = "200",
        description = "OAuth2 provider availability"
    )
    public ResponseEntity<Map<String, Boolean>> getOAuth2Providers() {
        return ResponseEntity.ok(Map.of(
                "google", oAuth2Config.isGoogleConfigured(),
                "github", oAuth2Config.isGithubConfigured()));
    }
}
