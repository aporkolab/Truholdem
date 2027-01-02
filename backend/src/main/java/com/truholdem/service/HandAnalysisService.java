package com.truholdem.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntFunction;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;

import com.truholdem.domain.value.Position;
import com.truholdem.dto.EVResult;
import com.truholdem.dto.EquityResult;
import com.truholdem.dto.GTORecommendationDto;
import com.truholdem.dto.GTORecommendationDto.ActionAlternative;
import com.truholdem.dto.GTORecommendationDto.HandStrengthCategory;
import com.truholdem.dto.HandAnalysisDto;
import com.truholdem.dto.HandAnalysisDto.ActionAnalysis;
import com.truholdem.dto.HandAnalysisDto.ActionAssessment;
import com.truholdem.dto.HandAnalysisDto.DecisionAnalysis;
import com.truholdem.dto.HandAnalysisDto.OverallAssessment;
import com.truholdem.dto.HandAnalysisDto.StreetAnalysis;
import com.truholdem.model.Card;
import com.truholdem.model.GamePhase;
import com.truholdem.model.HandHistory;
import com.truholdem.model.HandHistory.ActionRecord;
import com.truholdem.model.HandHistory.HandHistoryPlayer;
import com.truholdem.model.HandRange;
import com.truholdem.model.HandRanking;
import com.truholdem.model.HandType;
import com.truholdem.model.PlayerAction;
import com.truholdem.model.PositionType;
import com.truholdem.model.Suit;
import com.truholdem.model.Value;

/**
 * Tells how good a hand is, what the possible actions are worth and how well somebody played a hand.
 * The cards of the opponents come from an assumed range, and bets on later streets are left out of account.
 */
@Service
public class HandAnalysisService {

    private static final int DEFAULT_SIMULATIONS = 10_000;
    private static final int QUICK_SIMULATIONS = 2_000;
    /** With a narrow range, many opponents can rarely all get a hand. This limits how long I keep trying. */
    private static final int MAX_DEALS_PER_SIMULATION = 50;
    private static final int BOARD_SIZE = 5;

    private static final double SMALL_BET = 0.33;
    private static final double MEDIUM_BET = 0.66;
    private static final double RAISE_FACTOR = 2.5;

    private static final double VALUE_RAISE_EQUITY = 0.70;
    private static final double VALUE_BET_EQUITY = 0.65;
    private static final double THIN_VALUE_EQUITY = 0.45;
    private static final double BLUFF_EQUITY = 0.30;
    private static final double CALL_MARGIN = 0.05;

    private final HandEvaluator handEvaluator;

    public HandAnalysisService(HandEvaluator handEvaluator) {
        this.handEvaluator = handEvaluator;
    }

    // ---- Equity ----

    public EquityResult calculateEquity(List<Card> heroHand, List<Card> communityCards,
                                        HandRange villainRange, int opponents) {
        return calculateEquity(heroHand, communityCards, villainRange, opponents, DEFAULT_SIMULATIONS);
    }

    public EquityResult calculateEquityQuick(List<Card> heroHand, List<Card> communityCards, HandRange villainRange) {
        return calculateEquity(heroHand, communityCards, villainRange, 1, QUICK_SIMULATIONS);
    }

    /**
     * @throws IllegalArgumentException if the cards are not possible or leave no hand for the opponents
     */
    public EquityResult calculateEquity(List<Card> heroHand, List<Card> communityCards, HandRange villainRange,
                                        int opponents, int simulations) {
        List<Card> board = communityCards == null ? List.of() : communityCards;
        Set<Card> knownCards = checkCards(heroHand, board);
        List<List<Card>> villainHands = villainRange.generateHands(knownCards);
        if (villainHands.isEmpty()) {
            throw new IllegalArgumentException("No hand of the range is possible with these cards");
        }
        List<Card> deck = getOtherCards(knownCards);

        int done = 0;
        int wins = 0;
        int ties = 0;
        double potShares = 0;
        Map<HandType, Integer> handTypes = new EnumMap<>(HandType.class);
        long deals = (long) simulations * MAX_DEALS_PER_SIMULATION;
        while (done < simulations && deals-- > 0) {
            Set<Card> dealtCards = new HashSet<>();
            List<List<Card>> opponentHands = dealHands(villainHands, opponents, dealtCards);
            if (opponentHands.size() < opponents) {
                continue; // two of them got the same card
            }
            List<Card> fullBoard = dealBoard(board, deck, dealtCards);

            HandRanking ranking = handEvaluator.evaluate(heroHand, fullBoard);
            int equalHands = 0;
            boolean beaten = false;
            for (List<Card> opponentHand : opponentHands) {
                int comparison = ranking.compareTo(handEvaluator.evaluate(opponentHand, fullBoard));
                beaten |= comparison < 0;
                equalHands += comparison == 0 ? 1 : 0;
            }
            if (!beaten) {
                wins += equalHands == 0 ? 1 : 0;
                ties += equalHands == 0 ? 0 : 1;
                potShares += 1.0 / (equalHands + 1);
            }
            handTypes.merge(ranking.getHandType(), 1, Integer::sum);
            done++;
        }
        if (done == 0) {
            throw new IllegalArgumentException("The range is too narrow for " + opponents + " opponents");
        }

        Map<String, Double> handTypeBreakdown = new LinkedHashMap<>();
        for (Map.Entry<HandType, Integer> handType : handTypes.entrySet()) {
            handTypeBreakdown.put(handType.getKey().name(), (double) handType.getValue() / done);
        }
        return EquityResult.of(done, wins, ties, potShares, handTypeBreakdown);
    }

    private static Set<Card> checkCards(List<Card> heroHand, List<Card> board) {
        if (heroHand == null || heroHand.size() != 2) {
            throw new IllegalArgumentException("Hero must have exactly 2 hole cards");
        }
        if (board.size() > BOARD_SIZE) {
            throw new IllegalArgumentException("There can be at most " + BOARD_SIZE + " community cards");
        }
        Set<Card> cards = new HashSet<>(heroHand);
        cards.addAll(board);
        if (cards.size() < heroHand.size() + board.size()) {
            throw new IllegalArgumentException("Every card can be there only once");
        }
        return cards;
    }

    private static List<Card> getOtherCards(Set<Card> usedCards) {
        return Stream.of(Suit.values())
                .flatMap(suit -> Stream.of(Value.values()).map(value -> new Card(suit, value)))
                .filter(card -> !usedCards.contains(card))
                .toList();
    }

    /** @return fewer hands than asked for if a card came up twice */
    private static List<List<Card>> dealHands(List<List<Card>> range, int count, Set<Card> dealtCards) {
        List<List<Card>> hands = new ArrayList<>(count);
        while (hands.size() < count) {
            List<Card> hand = pickRandom(range);
            if (dealtCards.contains(hand.get(0)) || dealtCards.contains(hand.get(1))) {
                break;
            }
            dealtCards.addAll(hand);
            hands.add(hand);
        }
        return hands;
    }

    private static List<Card> dealBoard(List<Card> board, List<Card> deck, Set<Card> dealtCards) {
        List<Card> fullBoard = new ArrayList<>(board);
        while (fullBoard.size() < BOARD_SIZE) {
            Card card = pickRandom(deck);
            if (dealtCards.add(card)) {
                fullBoard.add(card);
            }
        }
        return fullBoard;
    }

    private static <T> T pickRandom(List<T> items) {
        return items.get(ThreadLocalRandom.current().nextInt(items.size()));
    }

    // ---- The value of the possible actions ----

    public Map<PlayerAction, EVResult> calculateAllEVs(List<Card> heroHand, List<Card> communityCards,
                                                       int potSize, int betToCall, HandRange villainRange) {
        return getOptions(createSpot(heroHand, communityCards, potSize, betToCall, villainRange));
    }

    private Spot createSpot(List<Card> heroHand, List<Card> communityCards, int potSize, int betToCall,
                            HandRange villainRange) {
        List<Card> board = communityCards == null ? List.of() : communityCards;
        return new Spot(heroHand, board, potSize, betToCall, Integer.MAX_VALUE, 1,
                calculateEquityQuick(heroHand, board, villainRange));
    }

    private static Map<PlayerAction, EVResult> getOptions(Spot spot) {
        Map<PlayerAction, EVResult> options = new EnumMap<>(PlayerAction.class);
        options.put(PlayerAction.FOLD, EVResult.forFold(spot.pot(), spot.equity()));
        if (spot.toCall() == 0) {
            options.put(PlayerAction.CHECK, EVResult.forCheck(spot.pot(), spot.equity()));
            int bet = Math.min(spot.stack(), Math.max(1, (int) (spot.pot() * MEDIUM_BET)));
            options.put(PlayerAction.BET, evaluate(PlayerAction.BET, bet, spot));
        } else {
            options.put(PlayerAction.CALL, evaluate(PlayerAction.CALL, spot.toCall(), spot));
            int raise = Math.min(spot.stack(), (int) (spot.toCall() * RAISE_FACTOR));
            if (raise > spot.toCall()) {
                options.put(PlayerAction.RAISE, evaluate(PlayerAction.RAISE, raise, spot));
            }
        }
        return options;
    }

    /** @param amount the chips that the action costs */
    private static EVResult evaluate(PlayerAction action, int amount, Spot spot) {
        return switch (action) {
            case FOLD -> EVResult.forFold(spot.pot(), spot.equity());
            case CHECK -> EVResult.forCheck(spot.pot(), spot.equity());
            case CALL -> EVResult.forCall(spot.pot(), amount, spot.equity());
            case BET, RAISE, ALL_IN -> {
                if (amount <= spot.toCall()) {
                    yield EVResult.forCall(spot.pot(), amount, spot.equity());
                }
                double foldEquity = estimateFoldEquity(spot, amount - spot.toCall());
                yield spot.toCall() == 0
                        ? EVResult.forBet(spot.pot(), amount, spot.equity(), foldEquity)
                        : EVResult.forRaise(spot.pot(), spot.toCall(), amount, spot.equity(), foldEquity);
            }
        };
    }

    /** Big bets and dangerous boards make opponents fold, and all of them have to. */
    private static double estimateFoldEquity(Spot spot, int bet) {
        double potShare = (double) bet / Math.max(1, spot.pot());
        double foldEquity = 0.30;
        if (potShare >= 1) {
            foldEquity += 0.15;
        } else if (potShare >= 0.6) {
            foldEquity += 0.10;
        } else if (potShare >= 0.3) {
            foldEquity += 0.05;
        }
        if (isFlushPossible(spot.board())) {
            foldEquity += 0.05;
        }
        if (isStraightPossible(spot.board())) {
            foldEquity += 0.05;
        }
        return Math.pow(foldEquity, spot.opponents());
    }

    // ---- Recommendations ----

    public GTORecommendationDto getGTORecommendation(List<Card> heroHand, List<Card> communityCards,
                                                     int potSize, int betToCall, Position position,
                                                     HandRange villainRange) {
        return recommend(createSpot(heroHand, communityCards, potSize, betToCall, villainRange), position);
    }

    private static GTORecommendationDto recommend(Spot spot, Position position) {
        return spot.toCall() == 0 ? recommendWithoutBet(spot, position) : recommendAgainstBet(spot, position);
    }

    private static GTORecommendationDto recommendWithoutBet(Spot spot, Position position) {
        double equity = spot.equity();
        if (equity >= VALUE_BET_EQUITY) {
            return recommend(spot, position, betFor(spot, MEDIUM_BET), HandStrengthCategory.VALUE_HEAVY, 0.85,
                    Map.of(PlayerAction.BET, 0.85, PlayerAction.CHECK, 0.15),
                    format("Strong hand with %.0f%% equity. Bet for value.", equity * 100),
                    List.of());
        }
        if (equity >= THIN_VALUE_EQUITY && position.isInPosition()) {
            return recommend(spot, position, betFor(spot, SMALL_BET), HandStrengthCategory.MEDIUM_STRENGTH, 0.65,
                    Map.of(PlayerAction.BET, 0.60, PlayerAction.CHECK, 0.40),
                    format("Medium hand with %.0f%% equity. Bet small for thin value.", equity * 100),
                    List.of("Check more against aggressive opponents"));
        }
        if (equity < BLUFF_EQUITY && canBluff(spot.hand())) {
            return recommend(spot, position, betFor(spot, MEDIUM_BET), HandStrengthCategory.BLUFF_CANDIDATE, 0.55,
                    Map.of(PlayerAction.BET, 0.55, PlayerAction.CHECK, 0.45),
                    format("With %.0f%% equity the hand rarely wins at showdown. Bluff.", equity * 100),
                    List.of("Bluff more against tight opponents", "Don't bluff opponents who always call"));
        }
        return recommend(spot, position, EVResult.forCheck(spot.pot(), equity), categorize(spot), 0.65,
                Map.of(PlayerAction.CHECK, 0.70, PlayerAction.BET, 0.30),
                format("%.0f%% equity is not enough to bet here. Check and keep the pot small.", equity * 100),
                List.of("Bet more against opponents who check back weak hands",
                        "Check more against aggressive opponents"));
    }

    private static GTORecommendationDto recommendAgainstBet(Spot spot, Position position) {
        double equity = spot.equity();
        double potOdds = spot.potOdds();
        EVResult raise = getOptions(spot).get(PlayerAction.RAISE);
        if (equity >= VALUE_RAISE_EQUITY && raise != null) {
            return recommend(spot, position, raise, HandStrengthCategory.VALUE_HEAVY, 0.80,
                    Map.of(PlayerAction.RAISE, 0.80, PlayerAction.CALL, 0.20),
                    format("Strong hand with %.0f%% equity. Raise for value.", equity * 100),
                    List.of());
        }
        boolean goodPrice = equity > potOdds + CALL_MARGIN;
        if (goodPrice || equity > potOdds - CALL_MARGIN && hasDraw(spot.hand(), spot.board())) {
            return recommend(spot, position, EVResult.forCall(spot.pot(), spot.toCall(), equity), categorize(spot),
                    goodPrice ? 0.70 : 0.50,
                    goodPrice
                            ? Map.of(PlayerAction.CALL, 0.75, PlayerAction.FOLD, 0.25)
                            : Map.of(PlayerAction.CALL, 0.55, PlayerAction.FOLD, 0.45),
                    format(goodPrice
                            ? "A call needs %.0f%% equity and there is %.0f%%."
                            : "A call needs %.0f%% equity and there is %.0f%%, but the draw can win more later.",
                            potOdds * 100, equity * 100),
                    List.of("Call less against passive opponents, their bets are strong",
                            "Call more against aggressive opponents"));
        }
        return recommend(spot, position, EVResult.forFold(spot.pot(), equity), categorize(spot), 0.85,
                Map.of(PlayerAction.FOLD, 0.90, PlayerAction.CALL, 0.10),
                format("A call needs %.0f%% equity and there is only %.0f%%. Fold.", potOdds * 100, equity * 100),
                List.of());
    }

    private static EVResult betFor(Spot spot, double potShare) {
        int bet = Math.min(spot.stack(), Math.max(1, (int) (spot.pot() * potShare)));
        return evaluate(PlayerAction.BET, bet, spot);
    }

    private static GTORecommendationDto recommend(Spot spot, Position position, EVResult choice,
                                                  HandStrengthCategory category, double confidence,
                                                  Map<PlayerAction, Double> mixedStrategy, String reasoning,
                                                  List<String> adjustments) {
        List<ActionAlternative> alternatives = bestFirst(getOptions(spot).values().stream()
                .filter(option -> option.action() != choice.action()))
                .map(option -> new ActionAlternative(
                        option.action(), option.amountRequired(), option.expectedValue(), option.explanation()))
                .toList();
        boolean bets = choice.action() == PlayerAction.BET || choice.action() == PlayerAction.RAISE;
        return new GTORecommendationDto(choice.action(), bets ? choice.amountRequired() : 0, mixedStrategy, category,
                reasoning, choice.expectedValue(), confidence, alternatives, adjustments,
                position.isInPosition()
                        ? "You act after most opponents. Bet thinner and bluff more often."
                        : "Most opponents act after you. Play fewer hands and keep the pot small.");
    }

    private static Stream<EVResult> bestFirst(Stream<EVResult> options) {
        return options.sorted(Comparator.comparingDouble(EVResult::expectedValue).reversed());
    }

    private static HandStrengthCategory categorize(Spot spot) {
        if (spot.equity() >= VALUE_RAISE_EQUITY) {
            return HandStrengthCategory.VALUE_HEAVY;
        }
        if (spot.equity() >= THIN_VALUE_EQUITY) {
            return HandStrengthCategory.MEDIUM_STRENGTH;
        }
        if (hasDraw(spot.hand(), spot.board())) {
            return HandStrengthCategory.DRAWING;
        }
        return canBluff(spot.hand()) ? HandStrengthCategory.BLUFF_CANDIDATE : HandStrengthCategory.TRASH;
    }

    private static boolean canBluff(List<Card> hand) {
        return hand.stream().anyMatch(card -> card.getValue().compareTo(Value.JACK) >= 0)
                || hand.get(0).getSuit() == hand.get(1).getSuit();
    }

    // ---- Boards ----

    /** Whether one more card can complete a flush or a straight that uses the hole cards. */
    private static boolean hasDraw(List<Card> hand, List<Card> board) {
        if (board.size() < 3 || board.size() == BOARD_SIZE) {
            return false;
        }
        boolean flushDraw = hand.stream().anyMatch(card -> countSuit(hand, card.getSuit())
                + countSuit(board, card.getSuit()) >= 4);
        int boardValues = toBits(board);
        int ownValues = toBits(hand) & ~boardValues;
        return flushDraw || straights().anyMatch(straight -> (ownValues & straight) != 0
                && Integer.bitCount((ownValues | boardValues) & straight) >= 4);
    }

    private static boolean isFlushPossible(List<Card> board) {
        return Stream.of(Suit.values()).anyMatch(suit -> countSuit(board, suit) >= 3);
    }

    private static boolean isStraightPossible(List<Card> board) {
        int values = toBits(board);
        return straights().anyMatch(straight -> Integer.bitCount(values & straight) >= 3);
    }

    private static long countSuit(List<Card> cards, Suit suit) {
        return cards.stream().filter(card -> card.getSuit() == suit).count();
    }

    /** Bits 1 to 13 stand for the values from two to ace. The ace is also bit 0, below the two. */
    private static int toBits(List<Card> cards) {
        int bits = 0;
        for (Card card : cards) {
            bits |= card.getValue() == Value.ACE ? 1 | 1 << 13 : 1 << card.getValue().ordinal() + 1;
        }
        return bits;
    }

    private static Stream<Integer> straights() {
        return Stream.iterate(0b11111, straight -> straight << 1).limit(10);
    }

    private static String describeBoard(List<Card> board) {
        if (board.isEmpty()) {
            return "pre-flop";
        }
        return String.join(" ", board.stream().map(Card::toNotation).toList())
                + (isFlushPossible(board) ? " (flush possible)" : "")
                + (isStraightPossible(board) ? " (straight possible)" : "");
    }

    // ---- Recorded hands ----

    /**
     * Compares every decision of a player with the alternatives. The opponents are assumed to hold a wide range.
     *
     * @throws IllegalArgumentException if the player was not in the hand
     */
    public HandAnalysisDto analyzeHand(HandHistory hand, String playerName) {
        HandHistoryPlayer hero = hand.getPlayers().stream()
                .filter(player -> playerName.equals(player.getPlayerName()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Player " + playerName + " not found in hand history"));
        List<Card> heroHand = getHoleCards(hero);
        Position position = getPosition(hand, hero);
        HandRange villainRange = HandRange.buttonOpen();
        Chips chips = new Chips(hand);

        Map<GamePhase, StreetAnalysis> streets = new EnumMap<>(GamePhase.class);
        List<DecisionAnalysis> keyDecisions = new ArrayList<>();
        for (GamePhase street : List.of(GamePhase.PRE_FLOP, GamePhase.FLOP, GamePhase.TURN, GamePhase.RIVER)) {
            int boardSize = street == GamePhase.PRE_FLOP ? 0 : street.ordinal() - GamePhase.FLOP.ordinal() + 3;
            if (boardSize > hand.getBoard().size() || chips.hasFolded(hero)) {
                break;
            }
            List<Card> board = hand.getBoard().stream()
                    .limit(boardSize)
                    .map(card -> new Card(Suit.valueOf(card.suit()), Value.valueOf(card.value())))
                    .toList();
            if (street != GamePhase.PRE_FLOP) {
                chips.startStreet();
            }

            Map<Integer, EquityResult> equities = new HashMap<>();
            IntFunction<EquityResult> equityAgainst = opponents -> equities.computeIfAbsent(opponents, count ->
                    calculateEquity(heroHand, board, villainRange, count, QUICK_SIMULATIONS));

            int potAtStart = chips.getPot();
            int opponentsAtStart = chips.countOpponents(hero);
            List<ActionAnalysis> actions = new ArrayList<>();
            for (int i = 0; i < hand.getActions().size(); i++) {
                ActionRecord action = hand.getActions().get(i);
                if (!street.name().equals(action.phase())) {
                    continue;
                }
                if (hero.getPlayerId().equals(action.playerId()) && !action.isBlind()) {
                    int opponents = chips.countOpponents(hero);
                    Spot spot = new Spot(heroHand, board, chips.getPotFor(hero), chips.getToCall(hero),
                            chips.getStack(hero), opponents, equityAgainst.apply(opponents));
                    ActionAnalysis analysis = analyzeAction(i, action, spot);
                    actions.add(analysis);
                    if (analysis.assessment().compareTo(ActionAssessment.QUESTIONABLE) >= 0) {
                        keyDecisions.add(explainDecision(street, analysis, spot, position));
                    }
                }
                chips.apply(action);
            }

            streets.put(street, new StreetAnalysis(street,
                    equityAgainst.apply(opponentsAtStart).equity(),
                    equityAgainst.apply(chips.countOpponents(hero)).equity(),
                    potAtStart, chips.getPot(), describeBoard(board), actions, summarize(actions)));
        }

        double evLost = streets.values().stream()
                .flatMap(street -> street.actions().stream())
                .mapToDouble(ActionAnalysis::evLost)
                .sum();
        return new HandAnalysisDto(hand.getId(), playerName, summarize(hand, hero),
                assess(evLost / Math.max(1, hand.getBigBlind()), keyDecisions.size()),
                evLost, streets, keyDecisions, suggest(keyDecisions), getStudyTopics(keyDecisions));
    }

    private static List<Card> getHoleCards(HandHistoryPlayer player) {
        if (player.getHoleCard1Suit() == null || player.getHoleCard2Suit() == null) {
            throw new IllegalArgumentException("The cards of " + player.getPlayerName() + " were not recorded");
        }
        return List.of(
                new Card(Suit.valueOf(player.getHoleCard1Suit()), Value.valueOf(player.getHoleCard1Value())),
                new Card(Suit.valueOf(player.getHoleCard2Suit()), Value.valueOf(player.getHoleCard2Value())));
    }

    private static Position getPosition(HandHistory hand, HandHistoryPlayer hero) {
        int seat = hand.getPlayers().indexOf(hero);
        int players = hand.getPlayers().size();
        return players < 2
                ? new Position(seat, PositionType.DEALER)
                : Position.calculate(seat, hand.getDealerPosition(), players);
    }

    private static ActionAnalysis analyzeAction(int index, ActionRecord action, Spot spot) {
        EVResult actual = evaluate(PlayerAction.valueOf(action.action()), action.amount(), spot);
        List<EVResult> options = bestFirst(getOptions(spot).values().stream()).toList();
        EVResult best = options.getFirst().expectedValue() > actual.expectedValue() ? options.getFirst() : actual;

        double evLost = best.expectedValue() - actual.expectedValue();
        ActionAssessment assessment = ActionAssessment.fromEVLoss(evLost, spot.pot());
        String reasoning = assessment == ActionAssessment.OPTIMAL
                ? "Correct play"
                : format("%s was worth %.1f chips more", best.action(), evLost);
        return new ActionAnalysis(index, action.action(), action.amount(), spot.equity(), spot.potOdds(),
                actual.expectedValue(), best.expectedValue(), best.action().name(), assessment, reasoning, options);
    }

    private static DecisionAnalysis explainDecision(GamePhase street, ActionAnalysis action, Spot spot,
                                                    Position position) {
        return new DecisionAnalysis(street,
                format("%s with a pot of %d: %s", getName(street), spot.pot(), describeBoard(spot.board())),
                action.action(), action.optimalAction(), action.evLost(), spot.equityResult(), action.options(),
                recommend(spot, position),
                format("%s instead of %s cost about %.1f chips.",
                        action.action(), action.optimalAction(), action.evLost()));
    }

    private static String getName(GamePhase street) {
        return street == GamePhase.PRE_FLOP ? "Pre-flop"
                : street.name().charAt(0) + street.name().substring(1).toLowerCase(Locale.ROOT);
    }

    private static String summarize(List<ActionAnalysis> actions) {
        long good = actions.stream().filter(ActionAnalysis::wasOptimal).count();
        return actions.isEmpty() ? "No actions" : good + "/" + actions.size() + " optimal decisions";
    }

    private static String summarize(HandHistory hand, HandHistoryPlayer hero) {
        boolean won = hero.getChipsWon() != null
                ? hero.getChipsWon() > 0
                : hero.getPlayerName().equals(hand.getWinnerName());
        String winningHand = hand.getWinningHandDescription();
        return format("Hand #%d: %s%s. Final pot: %d chips.", hand.getHandNumber(), won ? "Won" : "Lost",
                winningHand == null ? "" : " (" + winningHand + ")", hand.getFinalPot());
    }

    private static OverallAssessment assess(double bigBlindsLost, int keyDecisions) {
        if (bigBlindsLost < 0.5 && keyDecisions == 0) {
            return OverallAssessment.OPTIMAL;
        }
        if (bigBlindsLost < 1.5 && keyDecisions <= 1) {
            return OverallAssessment.GOOD;
        }
        if (bigBlindsLost < 3) {
            return OverallAssessment.MIXED;
        }
        return bigBlindsLost < 5 ? OverallAssessment.POOR : OverallAssessment.COSTLY;
    }

    private static List<String> suggest(List<DecisionAnalysis> keyDecisions) {
        if (keyDecisions.isEmpty()) {
            return List.of("Solid play overall. Keep studying position and pot odds.");
        }
        return keyDecisions.stream()
                .filter(decision -> !decision.actualAction().equals(decision.optimalAction()))
                .map(decision -> format("%s: consider %s instead of %s",
                        getName(decision.phase()), decision.optimalAction(), decision.actualAction()))
                .distinct()
                .toList();
    }

    private static List<String> getStudyTopics(List<DecisionAnalysis> keyDecisions) {
        Set<String> topics = new LinkedHashSet<>();
        for (DecisionAnalysis decision : keyDecisions) {
            if (decision.phase() == GamePhase.PRE_FLOP) {
                topics.add("Pre-flop hand selection and position");
            }
            if (decision.actualAction().equals(PlayerAction.CALL.name())
                    && decision.optimalAction().equals(PlayerAction.FOLD.name())) {
                topics.add("Pot odds and equity");
            }
            if (decision.actualAction().equals(PlayerAction.FOLD.name())) {
                topics.add("Defending against bets");
            }
            if (decision.actualAction().equals(decision.optimalAction())) {
                topics.add("Bet sizing");
            }
        }
        return topics.isEmpty() ? List.of("Mixed strategies", "Exploiting typical mistakes") : List.copyOf(topics);
    }

    private static String format(String text, Object... values) {
        return String.format(Locale.ROOT, text, values);
    }

    /**
     * What a player decides on.
     *
     * @param pot       what the player can win, including the bets of this street
     * @param opponents how many of them have not folded
     */
    private record Spot(List<Card> hand, List<Card> board, int pot, int toCall, int stack, int opponents,
                        EquityResult equityResult) {

        double equity() {
            return equityResult.equity();
        }

        double potOdds() {
            return toCall == 0 ? 0 : (double) toCall / (pot + toCall);
        }
    }

    /** Follows the chips through a recorded hand. */
    private static final class Chips {

        private final Set<UUID> playersInHand = new HashSet<>();
        private final Map<UUID, Integer> paidInHand = new HashMap<>();
        private final Map<UUID, Integer> paidOnStreet = new HashMap<>();
        private final int unrecordedBlinds;
        private int currentBet;

        Chips(HandHistory hand) {
            hand.getPlayers().forEach(player -> playersInHand.add(player.getPlayerId()));
            currentBet = hand.getBigBlind();
            // In older hands the blinds are not among the actions
            boolean blindsRecorded = hand.getActions().stream().anyMatch(ActionRecord::isBlind);
            unrecordedBlinds = blindsRecorded ? 0 : hand.getSmallBlind() + hand.getBigBlind();
        }

        void startStreet() {
            paidOnStreet.clear();
            currentBet = 0;
        }

        void apply(ActionRecord action) {
            paidInHand.merge(action.playerId(), action.amount(), Integer::sum);
            currentBet = Math.max(currentBet, paidOnStreet.merge(action.playerId(), action.amount(), Integer::sum));
            if (PlayerAction.FOLD.name().equals(action.action())) {
                playersInHand.remove(action.playerId());
            }
        }

        boolean hasFolded(HandHistoryPlayer player) {
            return !playersInHand.contains(player.getPlayerId());
        }

        int countOpponents(HandHistoryPlayer player) {
            return Math.max(1, hasFolded(player) ? playersInHand.size() : playersInHand.size() - 1);
        }

        int getPot() {
            return unrecordedBlinds + paidInHand.values().stream().mapToInt(Integer::intValue).sum();
        }

        /** What the player can win: from everybody at most as much as the player has to put in. */
        int getPotFor(HandHistoryPlayer player) {
            int ownShare = paidInHand.getOrDefault(player.getPlayerId(), 0) + getToCall(player);
            return unrecordedBlinds + paidInHand.values().stream().mapToInt(paid -> Math.min(paid, ownShare)).sum();
        }

        int getToCall(HandHistoryPlayer player) {
            int missing = currentBet - paidOnStreet.getOrDefault(player.getPlayerId(), 0);
            return Math.clamp(missing, 0, getStack(player));
        }

        int getStack(HandHistoryPlayer player) {
            return Math.max(0, player.getStartingChips() - paidInHand.getOrDefault(player.getPlayerId(), 0));
        }
    }
}
