package dev.lohrel.plasticmemories.core.memory;

import java.util.Objects;
import java.util.Optional;

/**
 * One persisted turn in a private player-NPC conversation.
 *
 * @param playerMessage player's line, or what happened when {@code world} is true
 * @param npcReply      companion's reply
 * @param time          when the turn occurred, empty for legacy turns without timestamps
 * @param world         true when the companion spoke unprompted about a world event
 */
public record ConversationTurn(String playerMessage, String npcReply, Optional<TurnTime> time, boolean world) {
    public static final int MAX_PLAYER_MESSAGE_LENGTH = 512;
    public static final int MAX_NPC_REPLY_LENGTH = 4_096;

    public ConversationTurn {
        Objects.requireNonNull(playerMessage, "playerMessage");
        Objects.requireNonNull(npcReply, "npcReply");
        Objects.requireNonNull(time, "time");
        if (playerMessage.isBlank() || playerMessage.length() > MAX_PLAYER_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("Invalid player message.");
        }
        if (npcReply.isBlank() || npcReply.length() > MAX_NPC_REPLY_LENGTH) {
            throw new IllegalArgumentException("Invalid NPC reply.");
        }
    }

    public ConversationTurn(String playerMessage, String npcReply, Optional<TurnTime> time) {
        this(playerMessage, npcReply, time, false);
    }

    public ConversationTurn(String playerMessage, String npcReply) {
        this(playerMessage, npcReply, Optional.empty());
    }

    /** Redacts private dialogue so accidental logging or exception formatting cannot leak it. */
    @Override
    public String toString() {
        return "ConversationTurn[playerLength=" + playerMessage.length()
                + ", npcLength=" + npcReply.length()
                + ", hasTime=" + time.isPresent()
                + ", world=" + world + "]";
    }
}
