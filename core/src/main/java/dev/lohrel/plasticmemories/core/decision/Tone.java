package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.npc.NpcExpression;
import java.util.Optional;

/** How the reply should read. The dialogue model is told this; it never picks it. */
public enum Tone {
    WARM,
    NEUTRAL,
    CURT,
    HOSTILE;

    /** The facial expression associated with this tone: a smile for warm, a frown for hostile. */
    public Optional<NpcExpression> expression() {
        return switch (this) {
            case WARM -> Optional.of(NpcExpression.HAPPY);
            case HOSTILE -> Optional.of(NpcExpression.ANGRY);
            default -> Optional.empty();
        };
    }
}
