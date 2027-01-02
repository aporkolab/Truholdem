package com.truholdem.dto;

import com.truholdem.model.TournamentType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateTournamentRequest(

    @NotBlank(message = "Tournament name is required")
    @Size(min = 3, max = 100, message = "Name must be between 3 and 100 characters")
    String name,

    @NotNull(message = "Tournament type is required")
    TournamentType type,

    @Min(value = 100, message = "Starting chips must be at least 100")
    @Max(value = 100000, message = "Starting chips cannot exceed 100,000")
    int startingChips,

    @Min(value = 2, message = "Minimum players must be at least 2")
    int minPlayers,

    @Min(value = 2, message = "Maximum players must be at least 2")
    @Max(value = 1000, message = "Maximum players cannot exceed 1,000")
    int maxPlayers,

    @Min(value = 0, message = "Buy-in cannot be negative")
    @Max(value = 100_000, message = "Buy-in cannot exceed 100,000")
    int buyIn,

    @Pattern(regexp = "(?i)TURBO|STANDARD|DEEP", message = "Blind structure must be TURBO, STANDARD or DEEP")
    String blindStructureType,

    @Min(value = 1, message = "A level must last at least 1 minute")
    @Max(value = 120, message = "A level cannot last longer than 120 minutes")
    Integer levelDurationMinutes,

    @Min(value = 0, message = "Rebuy amount cannot be negative")
    @Max(value = 100_000, message = "Rebuy amount cannot exceed 100,000")
    Integer rebuyAmount,

    @Min(value = 1, message = "Rebuy deadline level must be at least 1")
    Integer rebuyDeadlineLevel,

    @Min(value = 0, message = "Maximum rebuys cannot be negative")
    @Max(value = 10, message = "Maximum rebuys cannot exceed 10")
    Integer maxRebuys,

    @Min(value = 0, message = "Add-on amount cannot be negative")
    @Max(value = 100_000, message = "Add-on amount cannot exceed 100,000")
    Integer addOnAmount,

    @Min(value = 0, message = "Bounty amount cannot be negative")
    Integer bountyAmount,

    @Size(max = 20, message = "At most 20 places can be paid")
    List<@NotNull @Min(1) @Max(100) Integer> payoutStructure
) {

    public static CreateTournamentRequest sitAndGo(String name, int buyIn) {
        return new CreateTournamentRequest(
            name,
            TournamentType.SIT_AND_GO,
            1500,
            6,
            9,
            buyIn,
            "TURBO",
            null, null, null, null, null, null, null
        );
    }

    public static CreateTournamentRequest freezeout(String name, int buyIn, int maxPlayers) {
        return new CreateTournamentRequest(
            name,
            TournamentType.FREEZEOUT,
            1500,
            Math.min(10, maxPlayers),
            maxPlayers,
            buyIn,
            "STANDARD",
            null, null, null, null, null, null, null
        );
    }

    public static CreateTournamentRequest rebuy(String name, int buyIn, int maxPlayers) {
        return new CreateTournamentRequest(
            name,
            TournamentType.REBUY,
            1500,
            Math.min(10, maxPlayers),
            maxPlayers,
            buyIn,
            "STANDARD",
            null,
            buyIn,     
            6,         
            3,         
            buyIn * 2, 
            null,
            null
        );
    }

    public static CreateTournamentRequest bounty(String name, int buyIn, int bountyAmount, int maxPlayers) {
        return new CreateTournamentRequest(
            name,
            TournamentType.BOUNTY,
            1500,
            Math.min(10, maxPlayers),
            maxPlayers,
            buyIn,
            "STANDARD",
            null, null, null, null, null,
            bountyAmount,
            null
        );
    }
}
