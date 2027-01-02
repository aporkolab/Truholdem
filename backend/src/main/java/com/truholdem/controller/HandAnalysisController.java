package com.truholdem.controller;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.truholdem.config.api.ApiV1Config;
import com.truholdem.domain.value.Position;
import com.truholdem.dto.EVResult;
import com.truholdem.dto.EquityResult;
import com.truholdem.dto.GTORecommendationDto;
import com.truholdem.dto.HandAnalysisDto;
import com.truholdem.model.Card;
import com.truholdem.model.HandRange;
import com.truholdem.model.PlayerAction;
import com.truholdem.model.PositionType;
import com.truholdem.service.HandAnalysisService;
import com.truholdem.service.HandHistoryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@RestController
@ApiV1Config
@RequestMapping("/analysis")
@Tag(name = "Hand Analysis", description = "Equity, the value of actions, recommendations and the analysis of played hands")
@SecurityRequirement(name = "bearerAuth")
public class HandAnalysisController {

    private static final int DEFAULT_SIMULATIONS = 10_000;

    private static final List<RangePreset> PRESETS = List.of(
            RangePreset.of("premium", "Premium", "The best hands", HandRange.premiumRange()),
            RangePreset.of("earlyPosition", "Early Position", "Opening range under the gun",
                    HandRange.earlyPositionOpen()),
            RangePreset.of("middlePosition", "Middle Position", "Opening range in the middle",
                    HandRange.middlePositionOpen()),
            RangePreset.of("buttonOpen", "Button Open", "Wide opening range on the button", HandRange.buttonOpen()),
            RangePreset.of("bigBlindDefend", "Big Blind Defend", "Defence against an open from the button",
                    HandRange.bigBlindDefend()),
            RangePreset.of("threeBet", "3-Bet Range", "Strong hands and a few bluffs", HandRange.threeBetRange()),
            RangePreset.of("allPairs", "All Pairs", "All pocket pairs", HandRange.fromNotation("22+")),
            RangePreset.of("suitedConnectors", "Suited Connectors", "Connected hands of one suit",
                    HandRange.fromNotation("AKs, KQs, QJs, JTs, T9s, 98s, 87s, 76s, 65s, 54s, 43s, 32s")),
            RangePreset.of("broadway", "Broadway", "Two cards from ten to ace",
                    HandRange.fromNotation("TT+, ATs+, KTs+, QTs+, JTs, ATo+, KTo+, QTo+, JTo")));

    private final HandAnalysisService handAnalysisService;
    private final HandHistoryService handHistoryService;

    public HandAnalysisController(HandAnalysisService handAnalysisService, HandHistoryService handHistoryService) {
        this.handAnalysisService = handAnalysisService;
        this.handHistoryService = handHistoryService;
    }

    @PostMapping("/equity")
    @Operation(summary = "Calculate hand equity",
            description = "Simulates the rest of the cards against one or more opponents who hold hands from a range")
    @ApiResponse(responseCode = "200", description = "Equity calculated")
    @ApiResponse(responseCode = "400", description = "Invalid cards or range")
    public ResponseEntity<EquityResult> calculateEquity(@Valid @RequestBody EquityRequest request) {
        return ResponseEntity.ok(handAnalysisService.calculateEquity(
                parseCards(request.heroHand()),
                parseCards(request.communityCards()),
                getRange(request.villainRange(), request.villainPosition()),
                request.numOpponents() == null ? 1 : request.numOpponents(),
                request.simulations() == null ? DEFAULT_SIMULATIONS : request.simulations()));
    }

    @GetMapping("/equity/quick")
    @Operation(summary = "Quick equity calculation", description = "Fewer simulations against one opponent")
    @ApiResponse(responseCode = "200", description = "Equity calculated")
    @ApiResponse(responseCode = "400", description = "Invalid cards")
    public ResponseEntity<EquityResult> quickEquity(
            @RequestParam @NotBlank String heroHand,
            @RequestParam(required = false) String communityCards,
            @RequestParam(required = false) PositionType villainPosition) {
        return ResponseEntity.ok(handAnalysisService.calculateEquityQuick(
                parseCards(heroHand), parseCards(communityCards), getRange(null, villainPosition)));
    }

    @PostMapping("/ev")
    @Operation(summary = "Calculate the value of every action",
            description = "The expected value in chips compared to folding, by action")
    @ApiResponse(responseCode = "200", description = "Values calculated")
    @ApiResponse(responseCode = "400", description = "Invalid cards, range or pot")
    public ResponseEntity<Map<PlayerAction, EVResult>> calculateEV(@Valid @RequestBody EVRequest request) {
        return ResponseEntity.ok(handAnalysisService.calculateAllEVs(
                parseCards(request.heroHand()),
                parseCards(request.communityCards()),
                request.potSize(),
                request.betToCall() == null ? 0 : request.betToCall(),
                getRange(request.villainRange(), null)));
    }

    @PostMapping("/recommend")
    @Operation(summary = "Recommend an action",
            description = "The own position is given directly or by the seats at the table")
    @ApiResponse(responseCode = "200", description = "Recommendation calculated")
    @ApiResponse(responseCode = "400", description = "Invalid cards, range or pot")
    public ResponseEntity<GTORecommendationDto> getRecommendation(@Valid @RequestBody RecommendationRequest request) {
        return ResponseEntity.ok(handAnalysisService.getGTORecommendation(
                parseCards(request.heroHand()),
                parseCards(request.communityCards()),
                request.potSize(),
                request.betToCall() == null ? 0 : request.betToCall(),
                getPosition(request),
                getRange(request.villainRange(), request.villainPosition())));
    }

    @GetMapping("/hand/{handHistoryId}")
    @Operation(summary = "Analyse a played hand", description = "Compares the decisions of one player with the alternatives")
    @ApiResponse(responseCode = "200", description = "Hand analysed")
    @ApiResponse(responseCode = "400", description = "The player was not in this hand")
    @ApiResponse(responseCode = "404", description = "Hand not found")
    public ResponseEntity<HandAnalysisDto> analyzeHand(@PathVariable UUID handHistoryId,
                                                       @RequestParam String playerName) {
        return ResponseEntity.ok(handHistoryService.getHandHistory(handHistoryId)
                .map(hand -> handAnalysisService.analyzeHand(hand, playerName))
                .orElseThrow(() -> new NoSuchElementException("Hand history not found: " + handHistoryId)));
    }

    @GetMapping("/ranges/presets")
    @Operation(summary = "Get range presets", description = "Typical ranges to calculate with")
    @ApiResponse(responseCode = "200", description = "Presets returned")
    public ResponseEntity<List<RangePreset>> getRangePresets() {
        return ResponseEntity.ok(PRESETS);
    }

    private static List<Card> parseCards(String cards) {
        if (cards == null || cards.isBlank()) {
            return List.of();
        }
        return Arrays.stream(cards.split(",")).map(Card::parse).toList();
    }

    private static HandRange getRange(String notation, PositionType position) {
        return notation != null
                ? HandRange.fromNotation(notation)
                : HandRange.forPositionType(position == null ? PositionType.DEALER : position);
    }

    private static Position getPosition(RecommendationRequest request) {
        int seat = request.seatNumber() == null ? 0 : request.seatNumber();
        if (request.position() != null) {
            return new Position(seat, request.position());
        }
        return Position.calculate(seat,
                request.dealerPosition() == null ? 0 : request.dealerPosition(),
                request.totalPlayers() == null ? 6 : request.totalPlayers());
    }

    /** @param percentage how many percent of all starting hands belong to the range */
    public record RangePreset(String id, String name, String description, List<String> hands, double percentage) {

        static RangePreset of(String id, String name, String description, HandRange range) {
            return new RangePreset(id, name, description, range.getNotations(),
                    Math.round(range.getRangePercentage() * 10) / 10.0);
        }
    }

    public record EquityRequest(
            @Schema(description = "Two cards", example = "As,Kh")
            @NotBlank(message = "Hero hand is required")
            String heroHand,
            @Schema(description = "Up to five cards", example = "Qd,Jc,2s")
            String communityCards,
            @Schema(description = "Hands of the opponents; wins over villainPosition", example = "TT+,AQs+,AKo")
            String villainRange,
            @Schema(description = "Assumes the usual range of this position")
            PositionType villainPosition,
            @Min(1) @Max(9)
            Integer numOpponents,
            @Min(100) @Max(100_000)
            Integer simulations) {
    }

    public record EVRequest(
            @Schema(example = "As,Kh")
            @NotBlank(message = "Hero hand is required")
            String heroHand,
            @Schema(example = "Qd,Jc,2s")
            String communityCards,
            @NotNull(message = "Pot size is required") @Min(1) @Max(1_000_000_000)
            Integer potSize,
            @Min(0) @Max(100_000_000)
            Integer betToCall,
            @Schema(example = "TT+,AQs+,AKo")
            String villainRange) {
    }

    public record RecommendationRequest(
            @Schema(example = "As,Kh")
            @NotBlank(message = "Hero hand is required")
            String heroHand,
            @Schema(example = "Qd,Jc,2s")
            String communityCards,
            @NotNull(message = "Pot size is required") @Min(1) @Max(1_000_000_000)
            Integer potSize,
            @Min(0) @Max(100_000_000)
            Integer betToCall,
            @Schema(description = "The own position; wins over the seats")
            PositionType position,
            PositionType villainPosition,
            @Schema(example = "TT+,AQs+,AKo")
            String villainRange,
            @Min(0) @Max(9)
            Integer seatNumber,
            @Min(0) @Max(9)
            Integer dealerPosition,
            @Min(2) @Max(10)
            Integer totalPlayers) {
    }
}
