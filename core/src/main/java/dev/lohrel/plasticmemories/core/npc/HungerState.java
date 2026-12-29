package dev.lohrel.plasticmemories.core.npc;

/** Game-agnostic hunger band used by deterministic willingness checks. */
public enum HungerState {
    /** Fed well enough to take on any task. */
    FED,
    /** Hungry enough that heavy work waits for a meal. */
    HUNGRY,
    /** Critically hungry; heavy work is refused for starvation. */
    STARVING;

    public boolean isHungry() {
        return this == HUNGRY || this == STARVING;
    }

    public boolean isStarving() {
        return this == STARVING;
    }
}
