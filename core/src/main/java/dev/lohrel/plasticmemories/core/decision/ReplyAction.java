package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Server-authoritative gate for self-initiated skills parsed from reply gesture tags (ADR 003).
 *
 * <p>Only an active, implemented catalog skill may start, only while the NPC is idle and nothing
 * was asked of the server this turn, and only when deterministic {@link Willingness} agrees.
 */
public final class ReplyAction {
    private ReplyAction() {}

    /**
     * Resolves whether {@code gesture} may start a skill this turn, failing closed to empty for
     * null gestures, pure emotes, busy NPCs, any skill outcome this turn, retired/unimplemented/
     * unknown catalog skills, or refused willingness.
     */
    public static Optional<SkillDefinition> toStart(
            GestureDefinition gesture,
            NpcState state,
            Optional<SkillOutcome> thisTurn,
            SkillCatalog catalog) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(thisTurn, "thisTurn");
        Objects.requireNonNull(catalog, "catalog");
        if (gesture == null || state.busy() || thisTurn.isPresent()) {
            return Optional.empty();
        }
        return gesture.skillId()
                .flatMap(catalog::find)
                .filter(skill -> !skill.isNone() && !skill.retired() && skill.implemented())
                .filter(skill -> Willingness.of(state, skill).choice() == Compliance.OBEY);
    }

    /**
     * Gesture tags safe to offer in the reply prompt this turn: every pure emote plus only those
     * action-linked gestures the NPC can legally start right now.
     */
    public static List<GestureDefinition> offered(
            GestureCatalog gestures,
            NpcState state,
            Optional<SkillOutcome> thisTurn,
            SkillCatalog catalog) {
        Objects.requireNonNull(gestures, "gestures");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(thisTurn, "thisTurn");
        Objects.requireNonNull(catalog, "catalog");
        return gestures.all().stream()
                .filter(gesture -> !gesture.isAction() || toStart(gesture, state, thisTurn, catalog).isPresent())
                .toList();
    }
}
