package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.npc.HungerState;
import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class DecisionDirectionTest {

    private static final SkillDefinition NONE = V15TestCatalogue.CATALOG.none();

    private static DecisionResult decision(Compliance compliance, SkillDefinition skill, Tone tone) {
        return new DecisionResult(
                new DecisionAnswer<>(compliance, Map.of(compliance, 1.0), 1.0),
                new DecisionAnswer<>(skill, Map.of(skill, 1.0), 1.0),
                new DecisionAnswer<>(tone, Map.of(tone, 1.0), 1.0));
    }

    private static DecisionResult unsure(SkillDefinition nearly) {
        return new DecisionResult(
                new DecisionAnswer<>(Compliance.OBEY, Map.of(Compliance.OBEY, 1.0), 1.0),
                new DecisionAnswer<>(NONE, Map.of(nearly, 0.45, NONE, 0.35), 0.1),
                new DecisionAnswer<>(Tone.NEUTRAL, Map.of(Tone.NEUTRAL, 1.0), 1.0));
    }

    private static NpcState state(int relationship, NpcMood mood, int energy, Optional<String> activity, boolean night) {
        return new NpcState("farmer", relationship, mood, energy, activity, NpcDisposition.NEUTRAL, night);
    }

    private static String agreed(String skillId, SkillOutcome outcome) {
        return DecisionDirection.describe(
                decision(Compliance.OBEY, V15TestCatalogue.skill(skillId), Tone.NEUTRAL),
                state(70, NpcMood.HAPPY, 90, Optional.empty(), false),
                "",
                Optional.of(outcome));
    }

    @Test
    void agreeingReadsAsAgreeingAndCarriesNoExcuses() {
        String direction = DecisionDirection.describe(
                decision(Compliance.OBEY, V15TestCatalogue.skill("COOK"), Tone.WARM),
                state(70, NpcMood.HAPPY, 90, Optional.empty(), false));

        assertTrue(direction.contains("agreed to cook"), direction);
        assertTrue(direction.contains("warmly"), direction);
        assertFalse(direction.contains("Why:"), direction);
    }

    @Test
    void thirdPersonPronounsBecomeSecondPersonInDirection() {
        assertTrue(agreed("GIVE_ITEM", SkillOutcome.started()).contains("from your own pack"));
        assertTrue(agreed("GO_HOME", SkillOutcome.started()).contains("on your own"));
        assertTrue(agreed("EAT", SkillOutcome.started()).contains("eat something yourself"));
    }

    @Test
    void refusingExplainsItselfFromState() {
        String direction = DecisionDirection.describe(
                decision(Compliance.REFUSE, V15TestCatalogue.skill("CHOP"), Tone.HOSTILE),
                state(-60, NpcMood.MISERABLE, 10, Optional.empty(), true));

        assertTrue(direction.contains("refusing"), direction);
        assertTrue(direction.contains("you dislike this player"), direction);
        assertTrue(direction.contains("foul mood"), direction);
        assertTrue(direction.contains("worn out"), direction);
        assertFalse(direction.contains("dark"), direction);
        assertTrue(direction.contains("hostility"), direction);
    }

    @Test
    void aKissFromSomeoneNotCloseIsRefusedAsAKiss() {
        String direction = DecisionDirection.describe(
                decision(Compliance.REFUSE, V15TestCatalogue.skill("KISS"), Tone.NEUTRAL),
                state(30, NpcMood.CONTENT, 80, Optional.empty(), false));

        assertTrue(direction.contains("refusing to kiss the player"), direction);
        assertTrue(direction.contains("not close enough to this player"), direction);
    }

    @Test
    void anUnsureReadingOffersOnlyWhatSheWouldDoAndCanRun() {
        NpcState friend = state(70, NpcMood.CONTENT, 80, Optional.empty(), false);
        NpcState stranger = state(0, NpcMood.CONTENT, 80, Optional.empty(), false);

        String follow = DecisionDirection.describe(unsure(V15TestCatalogue.skill("FOLLOW")), friend);
        assertTrue(follow.contains("may be asking you to come along with the player"), follow);
        assertFalse(follow.contains("not asking you to do anything"), follow);

        String kiss = DecisionDirection.describe(unsure(V15TestCatalogue.skill("KISS")), stranger);
        String prospect = DecisionDirection.describe(unsure(V15TestCatalogue.skill("PROSPECT")), friend);
        String retired = DecisionDirection.describe(unsure(V15TestCatalogue.skill("WAVE")), friend);
        assertFalse(kiss.contains("may be asking"), kiss);
        assertFalse(prospect.contains("may be asking"), prospect);
        assertFalse(retired.contains("may be asking"), retired);
    }

    @Test
    void unimplementedAndRetiredSkillsReadAsBeyondWithoutExtraReasons() {
        NpcState unfriendly = state(-60, NpcMood.CONTENT, 80, Optional.empty(), false);
        String planned = DecisionDirection.describe(
                decision(Compliance.REFUSE, V15TestCatalogue.skill("PROSPECT"), Tone.NEUTRAL), unfriendly);
        String retired = DecisionDirection.describe(
                decision(Compliance.OBEY, V15TestCatalogue.skill("WAVE"), Tone.NEUTRAL), unfriendly);

        assertTrue(planned.contains("beyond you"), planned);
        assertFalse(planned.contains("Why:"), planned);
        assertTrue(retired.contains("beyond you"), retired);
        assertFalse(retired.contains("setting off"), retired);
    }

    @Test
    void aRequestBeyondHerIsSaidToBe() {
        DecisionResult beyond = decision(Compliance.OBEY, NONE, Tone.NEUTRAL).beyondHer();
        String direction = DecisionDirection.describe(beyond, state(70, NpcMood.CONTENT, 80, Optional.empty(), false));

        assertTrue(direction.contains("beyond you"), direction);
        assertFalse(direction.contains("making conversation"), direction);
    }

    @Test
    void sceneIsIncludedOnlyWhenActingAndBoundedSafely() {
        String scene = "The player is pointing at a wolf, about 12 blocks away.";
        String looking = DecisionDirection.describe(
                decision(Compliance.OBEY, V15TestCatalogue.skill("LOOK_THERE"), Tone.NEUTRAL),
                state(50, NpcMood.CONTENT, 80, Optional.empty(), false),
                scene);
        String refusing = DecisionDirection.describe(
                decision(Compliance.REFUSE, V15TestCatalogue.skill("LOOK_THERE"), Tone.NEUTRAL),
                state(50, NpcMood.CONTENT, 80, Optional.empty(), false),
                scene);
        String nullScene = DecisionDirection.describe(
                decision(Compliance.OBEY, V15TestCatalogue.skill("LOOK_THERE"), Tone.NEUTRAL),
                state(50, NpcMood.CONTENT, 80, Optional.empty(), false),
                null);

        assertTrue(looking.contains(scene), looking);
        assertFalse(refusing.contains("wolf"), refusing);
        assertTrue(nullScene.contains("setting off"), nullScene);

        String hugeScene = "s".repeat(DecisionDirection.MAX_SCENE_LENGTH + 200);
        String bounded = DecisionDirection.describe(
                decision(Compliance.OBEY, V15TestCatalogue.skill("LOOK_THERE"), Tone.NEUTRAL),
                state(50, NpcMood.CONTENT, 80, Optional.empty(), false),
                hugeScene);
        assertFalse(bounded.contains("s".repeat(DecisionDirection.MAX_SCENE_LENGTH + 1)));
    }

    @Test
    void smallTalkAndIgnoreArePlainlyDescribed() {
        String talk = DecisionDirection.describe(
                decision(Compliance.OBEY, NONE, Tone.NEUTRAL),
                state(30, NpcMood.CONTENT, 70, Optional.empty(), false));
        String ignore = DecisionDirection.describe(
                decision(Compliance.IGNORE, V15TestCatalogue.skill("FOLLOW"), Tone.HOSTILE),
                state(-95, NpcMood.MISERABLE, 10, Optional.empty(), false));

        assertTrue(talk.contains("making conversation"), talk);
        assertTrue(ignore.contains("ignoring the player"), ignore);
    }

    @Test
    void skillIdsNeverLeakIntoDirectionText() {
        NpcState friendly = state(40, NpcMood.CONTENT, 70, Optional.empty(), false);
        for (SkillDefinition skill : V15TestCatalogue.CATALOG.allSkills()) {
            String obey = DecisionDirection.describe(decision(Compliance.OBEY, skill, Tone.NEUTRAL), friendly);
            String refuse = DecisionDirection.describe(decision(Compliance.REFUSE, skill, Tone.NEUTRAL), friendly);
            String since = DecisionDirection.since(skill, SkillOutcome.done());

            assertFalse(obey.contains(skill.id()), "leaked " + skill.id() + " in: " + obey);
            assertFalse(refuse.contains(skill.id()), "leaked " + skill.id() + " in: " + refuse);
            assertFalse(since.contains(skill.id()), "leaked " + skill.id() + " in: " + since);
        }
    }

    @Test
    void outcomesShapeAgreedDirectionAndSinceText() {
        assertTrue(agreed("FOLLOW", SkillOutcome.started()).contains("setting off"));
        assertTrue(agreed("HUG", SkillOutcome.done()).contains("have just"));
        assertFalse(agreed("HUG", SkillOutcome.done()).contains("setting off"));

        String failed = agreed("BATH", SkillOutcome.failed("there is no shallow water nearby"));
        assertTrue(failed.contains("there is no shallow water nearby"), failed);
        assertTrue(failed.contains("do not pretend"), failed);
        assertTrue(failed.contains("handing anything over"), failed);
        assertFalse(failed.contains("setting off"), failed);

        String failedBlank = agreed("BATH", SkillOutcome.failed(""));
        assertFalse(failedBlank.contains(": ."), failedBlank);
        assertTrue(failedBlank.contains("you cannot. Say so plainly"), failedBlank);

        String failedPunctuated = agreed("BATH", SkillOutcome.failed("there is no shallow water nearby."));
        assertFalse(failedPunctuated.contains(".."), failedPunctuated);
        String failedExclaimed = agreed("BATH", SkillOutcome.failed("the furnace is blocked!"));
        assertFalse(failedExclaimed.contains("!."), failedExclaimed);
        String sincePunctuated = DecisionDirection.since(
                V15TestCatalogue.skill("COOK"), SkillOutcome.failed("no furnace nearby."));
        assertFalse(sincePunctuated.contains(".."), sincePunctuated);
        String sinceQuestion = DecisionDirection.since(
                V15TestCatalogue.skill("COOK"), SkillOutcome.failed("where did the furnace go?"));
        assertFalse(sinceQuestion.contains("?."), sinceQuestion);

        String noAnswer = agreed("COOK", SkillOutcome.noAnswer());
        assertTrue(noAnswer.contains("do not say you have started"), noAnswer);
        assertFalse(noAnswer.contains("setting off"), noAnswer);

        String startedNote = agreed("FETCH_ITEM", SkillOutcome.started("there are only 8 apples to bring"));
        assertTrue(startedNote.contains("There are only 8 apples to bring."), startedNote);

        String sinceDone = DecisionDirection.since(
                V15TestCatalogue.skill("FETCH_ITEM"), SkillOutcome.done("you brought 8 apples"));
        assertTrue(sinceDone.contains("you finished") && sinceDone.contains("You brought 8 apples."), sinceDone);

        String sinceFailed = DecisionDirection.since(
                V15TestCatalogue.skill("COOK"), SkillOutcome.failed("there is no furnace you can reach"));
        assertTrue(sinceFailed.contains("you had set off to cook")
                && sinceFailed.contains("there is no furnace you can reach"), sinceFailed);

        assertEquals("", DecisionDirection.since(V15TestCatalogue.skill("COOK"), SkillOutcome.started()));
        assertEquals("", DecisionDirection.since(NONE, SkillOutcome.done()));
    }

    @Test
    void refusalGestureTagCanBeCustomizedOmittedOrValidatedAgainstCatalog() {
        NpcState grumpy = state(-60, NpcMood.MISERABLE, 10, Optional.empty(), false);
        DecisionResult refuse = decision(Compliance.REFUSE, V15TestCatalogue.skill("CHOP"), Tone.NEUTRAL);

        String defaultRefuse = DecisionDirection.describe(refuse, grumpy);
        assertTrue(defaultRefuse.contains("{shake-head}"), defaultRefuse);

        String omitted = DecisionDirection.describe(refuse, grumpy, "", Optional.empty(), "");
        assertFalse(omitted.contains("{"), omitted);

        String customValid = DecisionDirection.describe(
                refuse, grumpy, "", Optional.empty(), "cross-arms", GestureCatalog.standard());
        assertTrue(customValid.contains("{cross-arms}"), customValid);

        String customInvalid = DecisionDirection.describe(
                refuse, grumpy, "", Optional.empty(), "not-a-gesture", GestureCatalog.standard());
        assertFalse(customInvalid.contains("{"), customInvalid);
    }

    @Test
    void directionAndSinceNeverExceedMaxLength() {
        SkillDefinition longSkill = new SkillDefinition(
                "LONG_WORK", "WORK", "FOOD", "w".repeat(500), 0.7, 0, true, false, false, false, java.util.Set.of());
        String longDetail = "d".repeat(SkillOutcome.MAX_DETAIL_LENGTH);
        String longScene = "s".repeat(DecisionDirection.MAX_SCENE_LENGTH);

        String dir = DecisionDirection.describe(
                decision(Compliance.OBEY, longSkill, Tone.HOSTILE),
                state(70, NpcMood.HAPPY, 90, Optional.empty(), false),
                longScene,
                Optional.of(SkillOutcome.started(longDetail)));
        String since = DecisionDirection.since(longSkill, SkillOutcome.failed(longDetail));

        assertTrue(dir.length() <= DecisionDirection.MAX_LENGTH, "dir length: " + dir.length());
        assertTrue(since.length() <= DecisionDirection.MAX_LENGTH, "since length: " + since.length());
    }

    @Test
    void hungerStateIsSpokenOfOnceAndNeverDuplicatedWithReasons() {
        NpcState hungry = new NpcState(
                "villager", 70, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.HUNGRY);
        NpcState starving = new NpcState(
                "villager", 70, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.STARVING);

        String chattingHungry = DecisionDirection.describe(decision(Compliance.OBEY, NONE, Tone.WARM), hungry);
        assertTrue(chattingHungry.contains("You are hungry."), chattingHungry);

        String chattingStarving = DecisionDirection.describe(decision(Compliance.OBEY, NONE, Tone.WARM), starving);
        assertTrue(chattingStarving.contains("You are starving."), chattingStarving);

        String refusingHungry = DecisionDirection.describe(
                decision(Compliance.REFUSE, V15TestCatalogue.skill("CHOP"), Tone.WARM), hungry);
        assertTrue(refusingHungry.contains("too hungry for hard work"), refusingHungry);
        assertFalse(refusingHungry.contains("You are hungry."), refusingHungry);

        String fed = DecisionDirection.describe(
                decision(Compliance.OBEY, NONE, Tone.WARM), state(70, NpcMood.CONTENT, 80, Optional.empty(), false));
        assertFalse(fed.contains("hungry"), fed);
    }
}
