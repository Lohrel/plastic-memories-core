package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ModelReplyParserTest {

    private static GestureDefinition std(String tag) {
        return GestureCatalog.standard().findByTag(tag).orElseThrow();
    }

    @Test
    void notesAndRemindersAreStrippedWhileKeepingCharacterBrackets() {
        assertEquals("*nods* Hello.", ModelReplyParser.dialogue("[Day 12, 08:15 morning · Rain] *nods* Hello."));
        assertEquals("*nods* Hello.", ModelReplyParser.dialogue("*nods* Hello.\n[Now reply as John: one short turn]"));
        assertEquals("[sighs] Fine.", ModelReplyParser.dialogue("[sighs] Fine."));
        assertEquals("Fine.", ModelReplyParser.dialogue(
                "[Now reply as John: one short turn. What you have decided: you found no [Iron Bars].]\nFine."));
        assertEquals("Sure, I'll grab it [smiles]", ModelReplyParser.dialogue(
                "[Now reply as John: one short turn] Sure, I'll grab it [smiles]"));
        assertEquals("Fine.", ModelReplyParser.dialogue(
                "[Now reply as John: one short turn. What you have decided: you found no [Iron Bars.] Fine."));
    }

    @Test
    void gestureTagsAreExtractedFromStartOrEndAndNormalized() {
        ModelReplyParser.Reply end = ModelReplyParser.parse("Fine. Just one. {nod}");
        assertEquals("Fine. Just one.", end.dialogue());
        assertEquals(Optional.of(std("nod")), end.gesture());

        ModelReplyParser.Reply start = ModelReplyParser.parse("{sigh} Fine, fine.");
        assertEquals("Fine, fine.", start.dialogue());
        assertEquals(Optional.of(std("sigh")), start.gesture());

        assertEquals(Optional.of(std("shake-head")), ModelReplyParser.parse("No. {Shake Head}").gesture());
        assertEquals("No.", ModelReplyParser.dialogue("No. {shake-head}"));
        assertEquals("Fine.", ModelReplyParser.dialogue("\"Fine.\" {nod}"));
        assertEquals("Fine.", ModelReplyParser.dialogue("Fine.\n{nod}"));
        assertEquals("Sure.", ModelReplyParser.dialogue("Sure. {nod}."));
    }

    @Test
    void prefersFirstActionLinkedGestureOverPlainEmote() {
        ModelReplyParser.Reply both = ModelReplyParser.parse("{nod} Okay, I'll come. {shrug}");
        assertEquals("Okay, I'll come.", both.dialogue());
        assertEquals(Optional.of(std("nod")), both.gesture());
        assertEquals(List.of("nod", "shrug"), both.tags());

        assertEquals(Optional.of(std("hug")), ModelReplyParser.parse("{nod} Okay, come here. {hug}").gesture());
        assertEquals(Optional.of(std("wave")), ModelReplyParser.parse("{wave} Hello!").gesture());
        assertFalse(ModelReplyParser.parse("{wave} Hello!").gesture().orElseThrow().isAction());

        ModelReplyParser.Reply offList = ModelReplyParser.parse("{grin} Okay. {smile} {shrug}");
        assertEquals("Okay.", offList.dialogue());
        assertEquals(Optional.of(std("shrug")), offList.gesture());
    }

    @Test
    void unknownTagsAreDroppedFromDialogueWithoutGestureAndInlineTagsStay() {
        ModelReplyParser.Reply grin = ModelReplyParser.parse("Come here, then. {grin}");
        assertEquals("Come here, then.", grin.dialogue());
        assertEquals(Optional.empty(), grin.gesture());
        assertEquals(List.of("grin"), grin.tags());
        assertEquals(Optional.empty(), ModelReplyParser.parse("Sure.").gesture());
        assertEquals("I said {nod} once.", ModelReplyParser.dialogue("I said {nod} once."));
    }

    @Test
    void customGestureCatalogOverridesRecognition() {
        GestureCatalog custom = GestureCatalog.of(List.of(GestureDefinition.emote("curtsy")));
        ModelReplyParser.Reply curtsy = ModelReplyParser.parse("Good evening. {curtsy}", custom);
        ModelReplyParser.Reply nod = ModelReplyParser.parse("Good evening. {nod}", custom);

        assertEquals(Optional.of(GestureDefinition.emote("curtsy")), curtsy.gesture());
        assertEquals(Optional.empty(), nod.gesture());
        assertEquals("Good evening.", nod.dialogue());
    }

    @Test
    void stripsLabelsQuotesAndFallsBackToEllipsis() {
        assertEquals("Sure, I'll see to it.",
                ModelReplyParser.dialogue("REPLY: Sure, I'll see to it.\nSKILL: COOK"));
        assertEquals("Of course.", ModelReplyParser.dialogue("Dialogue: Of course."));
        assertEquals("Right away.", ModelReplyParser.dialogue("RESPONSE: Right away."));
        assertEquals("Right away.", ModelReplyParser.dialogue("skill: NONE\nRight away."));

        assertEquals("Good morning to you.", ModelReplyParser.dialogue("\"Good morning to you.\""));
        assertEquals("She said \"hello\" to me.", ModelReplyParser.dialogue("She said \"hello\" to me."));
        assertEquals("\"Hello,\" she said, \"come in.\"",
                ModelReplyParser.dialogue("\"Hello,\" she said, \"come in.\""));
        assertEquals("First thought.\nSecond thought.",
                ModelReplyParser.dialogue("\"First thought.\"\n\"Second thought.\""));

        assertEquals("...", ModelReplyParser.dialogue(null));
        assertEquals("...", ModelReplyParser.dialogue("   "));
        assertEquals("...", ModelReplyParser.dialogue("SKILL: COOK"));
        ModelReplyParser.Reply wordless = ModelReplyParser.parse("{shrug}");
        assertEquals("...", wordless.dialogue());
        assertEquals(Optional.of(std("shrug")), wordless.gesture());
    }

    @Test
    void hostileInputsAreBoundedWithoutBreakingSurrogatesOrExceedingTagCap() {
        String hugeRaw = "x".repeat(ModelReplyParser.MAX_RAW_LENGTH * 3);
        assertEquals(ModelReplyParser.MAX_DIALOGUE_LENGTH, ModelReplyParser.dialogue(hugeRaw).length());

        String straddlingDialogue = "a".repeat(ModelReplyParser.MAX_DIALOGUE_LENGTH - 1) + "\uD83D\uDE00tail";
        String bounded = ModelReplyParser.dialogue(straddlingDialogue);
        assertEquals(ModelReplyParser.MAX_DIALOGUE_LENGTH - 1, bounded.length());
        assertFalse(Character.isHighSurrogate(bounded.charAt(bounded.length() - 1)));

        String manyTags = "{nod} ".repeat(40) + "Hello there." + " {shrug}".repeat(40);
        ModelReplyParser.Reply parsed = ModelReplyParser.parse(manyTags);
        assertEquals("Hello there.", parsed.dialogue());
        assertEquals(ModelReplyParser.MAX_TAGS, parsed.tags().size());
        assertEquals(Optional.of(std("nod")), parsed.gesture());

        ModelReplyParser.Reply blankTag = ModelReplyParser.parse("\"Hello.\" {   }");
        assertEquals("Hello.", blankTag.dialogue());
        assertEquals(List.of(), blankTag.tags());
        assertEquals(Optional.empty(), blankTag.gesture());
    }

    @Test
    void trailingTagExtractionIsLinearOnWhitespaceAndManyTags() {
        String withinRawLimit = "y" + " ".repeat(7_800) + "{nod}".repeat(60);
        ModelReplyParser.Reply parsed = assertTimeoutPreemptively(
                Duration.ofSeconds(1), () -> ModelReplyParser.parse(withinRawLimit));

        assertEquals("y", parsed.dialogue());
        assertEquals(ModelReplyParser.MAX_TAGS, parsed.tags().size());
        assertEquals(Optional.of(std("nod")), parsed.gesture());

        String overRawLimit = "y" + " ".repeat(8_000) + "{nod}".repeat(60);
        ModelReplyParser.Reply truncated = assertTimeoutPreemptively(
                Duration.ofSeconds(1), () -> ModelReplyParser.parse(overRawLimit));
        assertTrue(truncated.dialogue().startsWith("y"));
    }

    @Test
    void replyConstructorDefensivelyClampsDialogueAndTags() {
        String oversized = "a".repeat(ModelReplyParser.MAX_DIALOGUE_LENGTH - 1) + "\uD83D\uDE00tail";
        List<String> tooManyTags = java.util.Collections.nCopies(ModelReplyParser.MAX_TAGS + 10, "nod");

        ModelReplyParser.Reply reply = new ModelReplyParser.Reply(oversized, tooManyTags, Optional.empty());

        assertEquals(ModelReplyParser.MAX_DIALOGUE_LENGTH - 1, reply.dialogue().length());
        assertFalse(Character.isHighSurrogate(reply.dialogue().charAt(reply.dialogue().length() - 1)));
        assertEquals(ModelReplyParser.MAX_TAGS, reply.tags().size());
    }

    @Test
    void replyToStringRedactsSpokenDialogue() {
        String secretDialogue = "Meet me by the secret cave behind the waterfall.";
        ModelReplyParser.Reply reply = ModelReplyParser.parse(secretDialogue + " {nod}");

        String formatted = reply.toString();
        assertFalse(formatted.contains(secretDialogue), "Reply.toString must redact dialogue: " + formatted);
        assertFalse(formatted.contains("waterfall"), "Reply.toString must redact dialogue: " + formatted);
        assertTrue(formatted.contains("nod"), formatted);
    }
}
