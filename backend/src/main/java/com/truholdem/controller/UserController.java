package com.truholdem.controller;

import com.truholdem.config.api.ApiV1Config;
import com.truholdem.dto.ErrorResponse;
import com.truholdem.dto.MessageResponseDto;
import com.truholdem.dto.UserProfileDto;
import com.truholdem.dto.UserUpdateDto;
import com.truholdem.model.User;
import com.truholdem.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;


@RestController
@ApiV1Config
@RequestMapping("/users")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "User Management", description = "User profiles, admin controls, and role management")
public class UserController {

    private static final int MAX_DAYS = 3650;

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/profile")
    @Operation(
        summary = "Get current user profile",
        description = "Retrieve the authenticated user's profile information"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Profile retrieved successfully",
            content = @Content(schema = @Schema(implementation = UserProfileDto.class))
        ),
        @ApiResponse(
            responseCode = "401",
            description = "User not authenticated",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<UserProfileDto> getCurrentUserProfile(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(userService.getUserProfile(user.getId()));
    }

    @GetMapping("/profile/{userId}")
    @Operation(
        summary = "Get user profile by ID",
        description = "Retrieve any user's profile information. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Profile retrieved successfully",
            content = @Content(schema = @Schema(implementation = UserProfileDto.class))
        ),
        @ApiResponse(
            responseCode = "403",
            description = "Access denied - admin role required",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "404",
            description = "User not found",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserProfileDto> getUserProfile(
            @Parameter(description = "UUID of the user") @PathVariable UUID userId) {
        UserProfileDto profile = userService.getUserProfile(userId);
        return ResponseEntity.ok(profile);
    }

    @PutMapping("/profile")
    @Operation(
        summary = "Update user profile",
        description = "Update the authenticated user's profile information"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Profile updated successfully",
            content = @Content(schema = @Schema(implementation = UserProfileDto.class))
        ),
        @ApiResponse(
            responseCode = "400",
            description = "Invalid input data",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "409",
            description = "Email already exists",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    public ResponseEntity<UserProfileDto> updateProfile(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody UserUpdateDto updateDto) {
        return ResponseEntity.ok(userService.updateProfile(user.getId(), updateDto));
    }

    @PostMapping("/{userId}/deactivate")
    @Operation(
        summary = "Deactivate user",
        description = "Deactivate a user account, preventing login. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "User deactivated successfully",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "403",
            description = "Access denied - admin role required",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "404",
            description = "User not found",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MessageResponseDto> deactivateUser(
            @Parameter(description = "UUID of the user to deactivate") @PathVariable UUID userId) {
        userService.deactivateUser(userId);
        return ResponseEntity.ok(new MessageResponseDto("User deactivated successfully"));
    }

    @PostMapping("/{userId}/activate")
    @Operation(
        summary = "Activate user",
        description = "Activate a previously deactivated user account. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "User activated successfully",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "403",
            description = "Access denied - admin role required",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "404",
            description = "User not found",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MessageResponseDto> activateUser(
            @Parameter(description = "UUID of the user to activate") @PathVariable UUID userId) {
        userService.activateUser(userId);
        return ResponseEntity.ok(new MessageResponseDto("User activated successfully"));
    }

    @PostMapping("/{userId}/roles/{roleName}")
    @Operation(
        summary = "Add role to user",
        description = "Assign a role to a user for RBAC. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Role added successfully",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "403",
            description = "Access denied - admin role required",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "404",
            description = "User or role not found",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MessageResponseDto> addRoleToUser(
            @Parameter(description = "UUID of the user") @PathVariable UUID userId,
            @Parameter(description = "Role name (e.g., ADMIN, USER)") @PathVariable String roleName) {
        
        userService.addRoleToUser(userId, roleName);
        return ResponseEntity.ok(new MessageResponseDto("Role added successfully"));
    }

    @DeleteMapping("/{userId}/roles/{roleName}")
    @Operation(
        summary = "Remove role from user",
        description = "Remove a role from a user. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Role removed successfully",
            content = @Content(schema = @Schema(implementation = MessageResponseDto.class))
        ),
        @ApiResponse(
            responseCode = "403",
            description = "Access denied - admin role required",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        ),
        @ApiResponse(
            responseCode = "404",
            description = "User or role not found",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))
        )
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MessageResponseDto> removeRoleFromUser(
            @Parameter(description = "UUID of the user") @PathVariable UUID userId,
            @Parameter(description = "Role name to remove") @PathVariable String roleName) {
        
        userService.removeRoleFromUser(userId, roleName);
        return ResponseEntity.ok(new MessageResponseDto("Role removed successfully"));
    }

    @GetMapping("/active")
    @Operation(
        summary = "Get active users",
        description = "Retrieve list of all active user accounts. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Active users retrieved successfully"),
        @ApiResponse(responseCode = "403", description = "Access denied - admin role required")
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<UserProfileDto>> getActiveUsers() {
        return ResponseEntity.ok(userService.findActiveUsers());
    }

    @GetMapping("/recent")
    @Operation(
        summary = "Get recently active users",
        description = "Retrieve users who have been active within the specified period. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Recently active users retrieved successfully"),
        @ApiResponse(responseCode = "403", description = "Access denied - admin role required")
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<UserProfileDto>> getRecentlyActiveUsers(
            @Parameter(description = "Number of days to look back", example = "7")
            @RequestParam(defaultValue = "7") @Min(1) @Max(MAX_DAYS) int days) {
        return ResponseEntity.ok(userService.findUsersLoggedInSince(Instant.now().minus(Duration.ofDays(days))));
    }

    @GetMapping("/stats/new-users")
    @Operation(
        summary = "Get new user count",
        description = "Get count of users registered within the specified period. **Requires ADMIN role.**"
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "New user count retrieved successfully"),
        @ApiResponse(responseCode = "403", description = "Access denied - admin role required")
    })
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Long> getNewUserCount(
            @Parameter(description = "Number of days to look back", example = "30")
            @RequestParam(defaultValue = "30") @Min(1) @Max(MAX_DAYS) int days) {
        return ResponseEntity.ok(userService.countUsersCreatedSince(Instant.now().minus(Duration.ofDays(days))));
    }
}
