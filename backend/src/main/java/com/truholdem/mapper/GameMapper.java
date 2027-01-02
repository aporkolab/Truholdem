package com.truholdem.mapper;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import org.springframework.stereotype.Component;

import com.truholdem.dto.GameResponse;
import com.truholdem.dto.GameResponse.PlayerView;
import com.truholdem.model.Game;
import com.truholdem.model.Player;

/**
 * Decides which cards a client gets to see. The deck and the hole cards of the others never leave the
 * server while a hand is played.
 */
@Component
public class GameMapper {

    /** What everybody may see who watches the table. */
    public GameResponse toPublicResponse(Game game) {
        return toResponse(game, player -> false);
    }

    /**
     * What a player may see. Guests have no account: knowing the id of their game is what gives them
     * access to their cards.
     *
     * @param viewerId the user who asks, or null for a guest
     */
    public GameResponse toResponse(Game game, UUID viewerId) {
        return toResponse(game, player -> player.isGuest() || player.isOwnedBy(viewerId));
    }

    private GameResponse toResponse(Game game, Predicate<Player> isOwnSeat) {
        boolean showdown = game.isFinished() && game.getPlayersStillInHand().size() > 1;
        Player current = game.getCurrentPlayer();
        return new GameResponse(
                game.getId(),
                game.getHandNumber(),
                game.getPhase(),
                game.isFinished(),
                game.getSmallBlind(),
                game.getBigBlind(),
                game.getDealerPosition(),
                game.getButtonSeatPosition(),
                game.isDeadButton(),
                game.getPlayers().stream()
                        .map(player -> toView(player, isOwnSeat.test(player) || showdown && !player.isFolded()))
                        .toList(),
                List.copyOf(game.getCommunityCards()),
                game.getCurrentPlayerIndex(),
                game.getCurrentPot(),
                game.getPots(),
                game.getCurrentBet(),
                game.getMinRaiseAmount(),
                game.getLastRaiseAmount(),
                !game.isFinished() && current != null && game.isRaiseAllowed(current),
                game.getWinnerName(),
                game.getWinningHandDescription(),
                List.copyOf(game.getWinnerIds()),
                game.getCreatedAt(),
                game.getUpdatedAt());
    }

    private PlayerView toView(Player player, boolean cardsVisible) {
        return new PlayerView(
                player.getId(),
                player.getName(),
                player.isBot(),
                player.getSeatPosition(),
                player.getChips(),
                player.getBetAmount(),
                player.getTotalBetInRound(),
                player.isFolded(),
                player.isAllIn(),
                player.hasActed(),
                cardsVisible ? List.copyOf(player.getHand()) : List.of());
    }
}
