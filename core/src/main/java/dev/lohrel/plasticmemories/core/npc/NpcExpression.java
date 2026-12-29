package dev.lohrel.plasticmemories.core.npc;

/** Game-agnostic facial expression driven by state or conversational tone. */
public enum NpcExpression {
    NEUTRAL(false),
    CLOSED(false),
    HAPPY(true),
    SAD(false),
    ANGRY(true);

    private final boolean fromConversation;

    NpcExpression(boolean fromConversation) {
        this.fromConversation = fromConversation;
    }

    /** Whether conversational tone may request this expression; others come from body or world state. */
    public boolean fromConversation() {
        return fromConversation;
    }
}
