package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * Verifies Java builds the exact token layout and option markers recorded from the Python training
 * pipeline (golden.json), and that the recorded option descriptions still match the v15 catalogue.
 */
final class DecisionSequenceBuilderTest {
    private final JsonObject golden = load();

    @Test
    void buildsTheSameTokensAsTheTrainingCode() {
        DecisionTokenizer tokenizer = recordedTokenizer();
        String instructions = golden.get("instructions").getAsString();

        for (var element : golden.getAsJsonArray("cases")) {
            JsonObject expected = element.getAsJsonObject();
            LinkedHashMap<String, String> options = new LinkedHashMap<>();
            expected.getAsJsonObject("options").entrySet()
                    .forEach(option -> options.put(option.getKey(), option.getValue().getAsString()));

            DecisionSequence built = DecisionSequenceBuilder.build(
                    tokenizer, expected.get("text").getAsString(), instructions, options);

            assertArrayEquals(ints(expected.getAsJsonArray("ids")), built.ids(),
                    "token ids differ for case " + expected.get("best").getAsString());
            assertArrayEquals(ints(expected.getAsJsonArray("markers")), built.markers(),
                    "option markers differ for case " + expected.get("best").getAsString());
        }
    }

    @Test
    void everyOptionGetsAMarkerAndTheInputFits() {
        DecisionTokenizer tokenizer = recordedTokenizer();
        for (var element : golden.getAsJsonArray("cases")) {
            JsonObject expected = element.getAsJsonObject();
            LinkedHashMap<String, String> options = new LinkedHashMap<>();
            expected.getAsJsonObject("options").entrySet()
                    .forEach(option -> options.put(option.getKey(), option.getValue().getAsString()));

            DecisionSequence built = DecisionSequenceBuilder.build(
                    tokenizer, expected.get("text").getAsString(), golden.get("instructions").getAsString(), options);

            assertEquals(options.size(), built.markers().length);
            assertTrue(built.ids().length <= DecisionSequenceBuilder.MAX_LENGTH);
            for (int marker : built.markers()) {
                assertEquals(tokenizer.maskToken(), built.ids()[marker], "a marker must point at a mask token");
            }
        }
    }

    @Test
    void manyLongOptionsStillLeaveRoomForWhatThePlayerSaid() {
        DecisionTokenizer tokenizer = recordedTokenizer();
        LinkedHashMap<String, String> options = new LinkedHashMap<>();
        for (int index = 0; index < 8; index++) {
            options.put("SKILL_" + index, "a deliberately long description ".repeat(6));
        }

        DecisionSequence built = DecisionSequenceBuilder.build(tokenizer, "chop wood please", "What now?", options);

        assertEquals(8, built.markers().length, "no option may be dropped");
        assertTrue(built.ids().length <= DecisionSequenceBuilder.MAX_LENGTH);
    }

    @Test
    void theRecordedOptionsMatchTheLoadedV15Catalog() {
        for (var element : golden.getAsJsonArray("cases")) {
            JsonObject expected = element.getAsJsonObject();
            expected.getAsJsonObject("options").entrySet().forEach(option -> assertEquals(
                    V15TestCatalogue.skill(option.getKey()).description(),
                    option.getValue().getAsString(),
                    "golden.json records a different description for " + option.getKey()));
        }
    }

    private DecisionTokenizer recordedTokenizer() {
        Map<String, int[]> pieces = new LinkedHashMap<>();
        golden.getAsJsonObject("pieces").entrySet()
                .forEach(piece -> pieces.put(piece.getKey(), ints(piece.getValue().getAsJsonArray())));
        JsonObject special = golden.getAsJsonObject("specialTokens");
        return new DecisionTokenizer() {
            @Override
            public int[] encode(String text) {
                int[] recorded = pieces.get(text);
                if (recorded != null) {
                    return recorded;
                }
                String[] words = text.strip().split("\\s+");
                int[] ids = new int[words.length];
                for (int index = 0; index < words.length; index++) {
                    ids[index] = 1000 + Math.abs(words[index].hashCode() % 1000);
                }
                return ids;
            }

            @Override
            public int clsToken() {
                return special.get("cls").getAsInt();
            }

            @Override
            public int sepToken() {
                return special.get("sep").getAsInt();
            }

            @Override
            public int maskToken() {
                return special.get("mask").getAsInt();
            }

            @Override
            public int padToken() {
                return special.get("pad").getAsInt();
            }
        };
    }

    private static int[] ints(JsonArray array) {
        int[] values = new int[array.size()];
        for (int index = 0; index < array.size(); index++) {
            values[index] = array.get(index).getAsInt();
        }
        return values;
    }

    private static JsonObject load() {
        try (var stream = Objects.requireNonNull(
                DecisionSequenceBuilderTest.class.getResourceAsStream("/decision/golden.json"))) {
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception exception) {
            throw new IllegalStateException("golden.json is missing", exception);
        }
    }
}
