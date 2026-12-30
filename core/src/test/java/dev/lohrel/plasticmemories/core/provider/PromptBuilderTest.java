package dev.lohrel.plasticmemories.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.card.CharacterCard;
import dev.lohrel.plasticmemories.core.decision.DecisionDirection;
import dev.lohrel.plasticmemories.core.decision.GestureCatalog;
import dev.lohrel.plasticmemories.core.decision.GestureDefinition;
import dev.lohrel.plasticmemories.core.memory.ConversationMemory;
import dev.lohrel.plasticmemories.core.memory.TurnTime;
import dev.lohrel.plasticmemories.core.npc.NpcProfile;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class PromptBuilderTest {

    private static final ProviderSettings SETTINGS = ProviderSettings.create(
            "https://api.example.com/v1/chat/completions", "test-model", "sk-test");

    @Test
    void buildsOutcomeFirstPromptWithReworkedCardGeneralizedRulesAndMacros() {
        CharacterCard card = CharacterCard.of(
                "Seraphina",
                "{{char}} travels with {{user}}.",
                "Playful and sharp.",
                "*grins* Stay close, {{user}}!",
                "Exploring the northern valley.",
                "Hates cold rain.");
        ConversationMemory memory = ConversationMemory.empty()
                .append("Morning!", "*stretches* Good morning, **friend**!", Optional.of(new TurnTime(1_000L, 1_000L, 10_000L)));
        Moment now = new Moment(2_000L, 2_000L, "Clear", Optional.of("following you"), 20_000L);

        PromptInput input = PromptInput.builder(
                        SETTINGS, "Seraphina", memory, "Lead the way.", "You agreed to follow.")
                .profile(NpcProfile.create("Guide", "Loyal", "Red cloak", "Raised in the mountains"))
                .card(card)
                .persona(new PromptPersona("Alex", "A curious explorer."))
                .facts("The pack holds 4 apples.")
                .moment(now)
                .offeredGestures(List.of(GestureDefinition.emote("nod"), GestureDefinition.action("hug", "HUG")))
                .build();

        ProviderRequest request = new PromptBuilder().build(input);
        String system = request.messages().get(0).content();

        assertTrue(system.contains("Seraphina travels with Alex."));
        assertTrue(system.contains("Speech style: Stay close, Alex!"));
        assertTrue(system.contains("Notes: Hates cold rain."));
        assertTrue(system.contains("{nod} {hug}"));
        assertTrue(system.contains("any container, room, or inventory"));
        assertFalse(system.contains("chest, a room or your pack"));
        assertFalse(system.contains("First message"));
        assertFalse(system.contains("IMPORTED CARD DIRECTIVES"));

        // Remembered reply has single-asterisk narration stripped while keeping **bold** words.
        assertEquals("Good morning, friend!", request.messages().get(2).content());

        ProviderRequest.Message last = request.messages().get(request.messages().size() - 1);
        assertEquals("user", last.role());
        assertTrue(last.content().contains("[Day 1, 08:00 morning · Clear · She is: following you]"));
        assertTrue(last.content().contains("[Now reply as Seraphina:"));
        assertTrue(last.content().contains("What you have decided: You agreed to follow."));
    }

    @Test
    void placesLoreCorrectlyAndKeepsFinalMessageNonSystemOnDepthZeroSystemLore() {
        List<PromptLoreEntry> lore = List.of(
                PromptLoreEntry.beforeCharacter("Before char fact for {{user}}."),
                PromptLoreEntry.afterCharacter("After char fact for {{char}}."),
                PromptLoreEntry.atDepth(0, PromptLoreEntry.Role.SYSTEM, "Depth 0 system lore."));

        PromptInput input = PromptInput.builder(SETTINGS, "Mira", ConversationMemory.empty(), "Hi", "Just talking.")
                .lore(lore)
                .spoken(false)
                .offeredGestures(GestureCatalog.standard().emotesOnly())
                .build();

        ProviderRequest request = new PromptBuilder().build(input);
        String system = request.messages().get(0).content();
        assertTrue(system.contains("Before char fact for User."));
        assertTrue(system.contains("After char fact for Mira."));

        // Depth-0 SYSTEM lore sits right before the final user turn so the last message stays 'user'.
        ProviderRequest.Message beforeLast = request.messages().get(request.messages().size() - 2);
        ProviderRequest.Message last = request.messages().get(request.messages().size() - 1);
        assertEquals("system", beforeLast.role());
        assertEquals("Depth 0 system lore.", beforeLast.content());
        assertEquals("user", last.role());
        assertTrue(last.content().contains("(Nobody spoke. Hi)"));
    }

    @Test
    void dropsOversizedDirectionAndRedactsPromptObjectsToString() {
        String hugeDirection = "x".repeat(DecisionDirection.MAX_LENGTH + 50);
        PromptInput input = PromptInput.builder(SETTINGS, "Mira", ConversationMemory.empty(), "Secret player line", hugeDirection)
                .persona(new PromptPersona("SecretName", "Secret persona bio"))
                .lore(List.of(PromptLoreEntry.beforeCharacter("Secret lore entry")))
                .build();

        ProviderRequest request = new PromptBuilder().build(input);
        String system = request.messages().get(0).content();
        assertFalse(system.contains(hugeDirection));

        assertFalse(input.toString().contains("Secret player line"));
        assertFalse(input.persona().toString().contains("SecretName"));
        assertFalse(input.persona().toString().contains("Secret persona bio"));
        assertFalse(input.lore().get(0).toString().contains("Secret lore entry"));
    }

    @Test
    void enforcesProviderRequestBudgetsPreservesResponseRulesAndKeepsReminderOnFinalUserTurn() {
        CharacterCard maxCard = CharacterCard.of(
                "Seraphina",
                "d".repeat(CharacterCard.MAX_DESCRIPTION_LENGTH),
                "p".repeat(CharacterCard.MAX_PERSONALITY_LENGTH),
                "s".repeat(CharacterCard.MAX_SPEECH_STYLE_LENGTH),
                "c".repeat(CharacterCard.MAX_SCENARIO_LENGTH),
                "n".repeat(CharacterCard.MAX_NOTES_LENGTH));
        List<PromptLoreEntry> hugeLore = new java.util.ArrayList<>();
        hugeLore.add(PromptLoreEntry.beforeCharacter("b".repeat(PromptLoreEntry.MAX_CONTENT_LENGTH)));
        hugeLore.add(PromptLoreEntry.afterCharacter("a".repeat(PromptLoreEntry.MAX_CONTENT_LENGTH)));
        hugeLore.add(PromptLoreEntry.atDepth(0, PromptLoreEntry.Role.ASSISTANT, "Assistant depth-0 lore"));
        for (int i = 0; i < 80; i++) {
            hugeLore.add(PromptLoreEntry.atDepth(1, PromptLoreEntry.Role.USER, "Depth lore " + i));
        }

        PromptInput input = PromptInput.builder(
                        SETTINGS, "Seraphina", ConversationMemory.empty(), "Hi", "You agreed to wait.")
                .profile(NpcProfile.create(
                        "x".repeat(NpcProfile.MAX_DESCRIPTION_LENGTH),
                        "y".repeat(NpcProfile.MAX_PERSONALITY_LENGTH),
                        "z".repeat(NpcProfile.MAX_APPEARANCE_LENGTH),
                        "w".repeat(NpcProfile.MAX_BACKSTORY_LENGTH)))
                .card(maxCard)
                .persona(new PromptPersona("{{char}}", "Persona mentions {{user}}"))
                .lore(hugeLore)
                .build();

        ProviderRequest request = new PromptBuilder().build(input);

        assertTrue(request.messages().size() <= ProviderRequest.MAX_MESSAGES);
        String system = request.messages().get(0).content();
        assertTrue(system.length() <= ProviderRequest.MAX_MESSAGE_CONTENT_LENGTH);
        assertTrue(system.contains("What you have decided, which has already happened and cannot be argued with: You agreed to wait."));
        assertTrue(system.contains("Write only the words Seraphina says out loud"));

        ProviderRequest.Message last = request.messages().get(request.messages().size() - 1);
        assertEquals("user", last.role());
        assertTrue(last.content().contains("[Now reply as Seraphina:"));

        // Persona named "{{char}}" is NOT re-expanded into npcName in the persona intro line.
        PromptInput macroGuard = PromptInput.builder(SETTINGS, "Seraphina", ConversationMemory.empty(), "Hi", "Talk.")
                .persona(new PromptPersona("{{char}}", "Desc for {{char}}"))
                .build();
        String guardSystem = new PromptBuilder().build(macroGuard).messages().get(0).content();
        assertTrue(guardSystem.contains("The player you are talking to is {{char}}."));
        assertTrue(guardSystem.contains("Desc for Seraphina"));
    }
}
