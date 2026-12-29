package dev.lohrel.plasticmemories.core.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class ConversationMemoryTest {
    @Test
    void keepsOnlyTheNewestTwelveConversationTurns() {
        ConversationMemory memory = ConversationMemory.empty();

        for (int index = 0; index < 13; index++) {
            memory = memory.append("player-" + index, "npc-" + index);
        }

        assertEquals(12, memory.turns().size());
        assertEquals("player-1", memory.turns().getFirst().playerMessage());
        assertEquals("npc-12", memory.turns().getLast().npcReply());
    }

    @Test
    void dropsOldestTurnsWhenTotalCharacterBoundIsExceeded() {
        ConversationMemory memory = ConversationMemory.empty();
        String longReply = "r".repeat(ConversationTurn.MAX_NPC_REPLY_LENGTH);

        for (int index = 0; index < 8; index++) {
            memory = memory.append("msg-" + index, longReply);
        }

        int totalChars = memory.turns().stream()
                .mapToInt(t -> t.playerMessage().length() + t.npcReply().length())
                .sum();
        assertEquals(5, memory.turns().size());
        assertEquals("msg-7", memory.turns().getLast().playerMessage());
        assertFalse(totalChars > ConversationMemory.MAX_TOTAL_CHARACTERS);
    }

    @Test
    void toStringRedactsPrivateDialogueOnTurnAndMemory() {
        String playerSecret = "hidden player confession";
        String npcSecret = "private companion reply";
        ConversationTurn turn = new ConversationTurn(playerSecret, npcSecret, Optional.of(new TurnTime(10, 20, 30)));
        ConversationMemory memory = ConversationMemory.empty().append(playerSecret, npcSecret);

        assertFalse(turn.toString().contains(playerSecret), turn.toString());
        assertFalse(turn.toString().contains(npcSecret), turn.toString());
        assertFalse(memory.toString().contains(playerSecret), memory.toString());
        assertFalse(memory.toString().contains(npcSecret), memory.toString());
    }

    @Test
    void validatesTurnTimeAndKeyBounds() {
        assertThrows(IllegalArgumentException.class, () -> new TurnTime(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new TurnTime(0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new TurnTime(0, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new ConversationTurn(" ", "hi"));
        assertThrows(IllegalArgumentException.class, () -> new ConversationTurn("hi", " "));
        assertThrows(IllegalArgumentException.class, () -> new ConversationMemoryKey(" ", UUID.randomUUID(), UUID.randomUUID()));
    }
}
