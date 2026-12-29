package dev.lohrel.plasticmemories.core.npc;

import java.util.Objects;
import java.util.Optional;

/**
 * Game-agnostic snapshot of an NPC's decision-relevant state.
 *
 * @param profession      free-form role label, e.g. "farmer"
 * @param relationship    -100 (hostile) to 100 (devoted)
 * @param mood            current emotional state
 * @param energy          0 (exhausted) to 100 (fresh)
 * @param currentActivity active task identifier when busy, empty when idle
 * @param disposition     lasting temperament
 * @param night           whether it is currently night in the game world
 * @param hunger          game-agnostic hunger state (defaults to {@link HungerState#FED})
 */
public record NpcState(
        String profession,
        int relationship,
        NpcMood mood,
        int energy,
        Optional<String> currentActivity,
        NpcDisposition disposition,
        boolean night,
        HungerState hunger) {

    public NpcState {
        Objects.requireNonNull(profession, "profession");
        Objects.requireNonNull(mood, "mood");
        Objects.requireNonNull(currentActivity, "currentActivity");
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(hunger, "hunger");
        relationship = Math.clamp(relationship, -100, 100);
        energy = Math.clamp(energy, 0, 100);
    }

    /** Convenience constructor for games or NPCs without hunger simulation (defaults to FED). */
    public NpcState(
            String profession,
            int relationship,
            NpcMood mood,
            int energy,
            Optional<String> currentActivity,
            NpcDisposition disposition,
            boolean night) {
        this(profession, relationship, mood, energy, currentActivity, disposition, night, HungerState.FED);
    }

    public boolean busy() {
        return currentActivity.isPresent();
    }

    public boolean hungry() {
        return hunger.isHungry();
    }

    public boolean starving() {
        return hunger.isStarving();
    }
}
