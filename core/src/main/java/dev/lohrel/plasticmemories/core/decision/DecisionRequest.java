package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Objects;

/**
 * What the engine decides from: the NPC's state, what the player just said, and the skills the
 * server can actually run. No conversation history leaves the conversation for this.
 */
public record DecisionRequest(NpcState state, String playerMessage, List<SkillDefinition> availableSkills) {
    /** Hard character bound enforced before native JNI tokenization or regex normalization. */
    public static final int MAX_MESSAGE_LENGTH = 4096;

    public DecisionRequest {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(playerMessage, "playerMessage");
        if (playerMessage.length() > MAX_MESSAGE_LENGTH) {
            int end = MAX_MESSAGE_LENGTH;
            if (Character.isHighSurrogate(playerMessage.charAt(end - 1))) {
                end--;
            }
            playerMessage = playerMessage.substring(0, end);
        }
        availableSkills = List.copyOf(Objects.requireNonNull(availableSkills, "availableSkills"));
    }

    /** Redacts private player dialogue so accidental logging or exception formatting cannot leak it. */
    @Override
    public String toString() {
        return "DecisionRequest[state=" + state + ", availableSkills=" + availableSkills.size() + "]";
    }
}
