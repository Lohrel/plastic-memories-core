package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.lohrel.plasticmemories.core.decision.BundledDecisionModel.Result;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class BundledDecisionModelTest {
    @TempDir
    Path target;

    @Test
    void unpacksTheModelAndOnlyThisPlatformsLibraries() throws Exception {
        Result result = BundledDecisionModel.install(jar("v9", files()), target, "linux-x64");

        assertEquals(Result.INSTALLED, result);
        assertEquals("skills", Files.readString(target.resolve("model.onnx")));
        assertEquals("linux", Files.readString(target.resolve("native/libtokenizers.so")));
        assertFalse(Files.exists(target.resolve("native/tokenizers.dll")), "another platform's library");
        assertTrue(Files.exists(target.resolve("bundle.properties")));
    }

    @Test
    void anUnchangedBundleIsLeftAsItIs() throws Exception {
        BundledDecisionModel.install(jar("v9", files()), target, "linux-x64");

        assertEquals(Result.UP_TO_DATE, BundledDecisionModel.install(jar("v9", files()), target, "linux-x64"));
    }

    @Test
    void aNewerBundleReplacesTheOneItUnpacked() throws Exception {
        BundledDecisionModel.install(jar("v9", files()), target, "linux-x64");
        Map<String, String> newer = files();
        newer.put("model.onnx", "better skills");

        assertEquals(Result.INSTALLED, BundledDecisionModel.install(jar("v10", newer), target, "linux-x64"));
        assertEquals("better skills", Files.readString(target.resolve("model.onnx")));
    }

    @Test
    void aModelInstalledByHandIsNeverOverwritten() throws Exception {
        Files.writeString(target.resolve("model.onnx"), "my own model");

        assertEquals(Result.LEFT_ALONE, BundledDecisionModel.install(jar("v9", files()), target, "linux-x64"));
        assertEquals("my own model", Files.readString(target.resolve("model.onnx")));
    }

    @Test
    void aFileThatDoesNotMatchItsChecksumIsNotInstalled() throws Exception {
        Map<String, String> contents = files();
        Function<String, InputStream> jar = jar("v9", contents);
        Function<String, InputStream> corrupt = name -> name.equals("model.onnx")
                ? stream("truncated") : jar.apply(name);

        assertEquals(Result.FAILED, BundledDecisionModel.install(corrupt, target, "linux-x64"));
        assertFalse(Files.exists(target.resolve("bundle.properties")), "a half install must not look finished");
    }

    @Test
    void anInstallCutShortIsFinishedNextTime() throws Exception {
        Function<String, InputStream> jar = jar("v9", files());
        Function<String, InputStream> failsLate = name -> name.startsWith("native/") ? null : jar.apply(name);
        assertEquals(Result.FAILED, BundledDecisionModel.install(failsLate, target, "linux-x64"));
        assertTrue(Files.exists(target.resolve("model.onnx")), "the model got unpacked before the failure");

        assertEquals(Result.INSTALLED, BundledDecisionModel.install(jar, target, "linux-x64"));
    }

    @Test
    void namesThatCouldEscapeTheFolderAreRefused() throws Exception {
        Map<String, String> contents = files();
        contents.put("../../mods/evil.jar", "x");

        assertEquals(Result.FAILED, BundledDecisionModel.install(jar("v9", contents), target, "linux-x64"));
        assertFalse(Files.exists(target.resolveSibling("mods")));
    }

    @Test
    void upToDateMeansTheSameFilesNotJustTheSameName() throws Exception {
        BundledDecisionModel.install(jar("v9", files()), target, "linux-x64");
        Map<String, String> newerLibrary = files();
        newerLibrary.put("native/linux-x64/libtokenizers.so", "linux, rebuilt");

        assertEquals(Result.INSTALLED, BundledDecisionModel.install(jar("v9", newerLibrary), target, "linux-x64"));
        assertEquals("linux, rebuilt", Files.readString(target.resolve("native/libtokenizers.so")));

        Files.delete(target.resolve("native/libtokenizers.so"));
        assertEquals(Result.INSTALLED, BundledDecisionModel.install(jar("v9", newerLibrary), target, "linux-x64"));
    }

    @Test
    void aPlatformWithoutLibrariesUnpacksNothing() throws Exception {
        assertEquals(Result.UNSUPPORTED_PLATFORM, BundledDecisionModel.install(jar("v9", files()), target, null));
        assertFalse(Files.exists(target.resolve("model.onnx")));
    }

    @Test
    void dotSegmentsAreRefusedToo() throws Exception {
        Map<String, String> contents = files();
        contents.put("native/linux-x64/..", "x");

        assertEquals(Result.FAILED, BundledDecisionModel.install(jar("v9", contents), target, "linux-x64"));
    }

    @Test
    void reservedManifestNamesAreRefused() throws Exception {
        for (String reserved : java.util.List.of(
                "bundle.properties", "bundle.properties.pending", "bundle.properties.lock", "native")) {
            Map<String, String> contents = files();
            contents.put(reserved, "hijack");
            assertEquals(Result.FAILED, BundledDecisionModel.install(jar("v9", contents), target, "linux-x64"),
                    "reserved name must be rejected: " + reserved);
        }
    }

    @Test
    void emptyManifestFailsClosed() throws Exception {
        Function<String, InputStream> emptyManifest = name -> name.equals(BundledDecisionModel.MANIFEST)
                ? stream("id=empty\n") : null;

        assertEquals(Result.FAILED, BundledDecisionModel.install(emptyManifest, target, "linux-x64"));
        assertFalse(Files.exists(target.resolve("bundle.properties")));
    }

    @Test
    void symlinkedNativeDirectoryEscapeIsRefused(@TempDir Path outside) throws Exception {
        Files.createSymbolicLink(target.resolve("native"), outside);

        assertEquals(Result.FAILED, BundledDecisionModel.install(jar("v9", files()), target, "linux-x64"));
        assertFalse(Files.exists(outside.resolve("libtokenizers.so")));
    }

    @Test
    void partialFileIsCleanedUpWhenStreamReadThrows() throws Exception {
        Map<String, String> contents = files();
        Function<String, InputStream> jar = jar("v9", contents);
        Function<String, InputStream> failingStream = name -> name.equals("model.onnx")
                ? new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("truncated read");
                    }
                }
                : jar.apply(name);

        assertEquals(Result.FAILED, BundledDecisionModel.install(failingStream, target, "linux-x64"));
        try (var list = Files.list(target)) {
            assertTrue(list.noneMatch(p -> p.getFileName().toString().endsWith(".partial")),
                    "partial temp files must be cleaned up on read error");
        }
    }

    @Test
    void overlappingLockInSameJvmReturnsBusy() throws Exception {
        Files.createDirectories(target);
        try (var channel = java.nio.channels.FileChannel.open(
                target.resolve("bundle.properties.lock"),
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            assertTrue(lock != null);
            assertEquals(Result.BUSY, BundledDecisionModel.install(jar("v9", files()), target, "linux-x64"));
        }
    }

    @Test
    void anUnfinishedInstallIsReportedAsSuch() throws Exception {
        Function<String, InputStream> jar = jar("v9", files());
        BundledDecisionModel.install(name -> name.startsWith("native/") ? null : jar.apply(name), target, "linux-x64");

        assertTrue(BundledDecisionModel.unfinished(target));
        BundledDecisionModel.install(jar, target, "linux-x64");
        assertFalse(BundledDecisionModel.unfinished(target));
    }

    @Test
    void theNormalJarHasNothingToInstall() {
        assertEquals(Result.NOT_BUNDLED, BundledDecisionModel.install(name -> null, target, "linux-x64"));
    }

    @Test
    void platformsTheBundleCarries() {
        assertEquals("linux-x64", BundledDecisionModel.platform("Linux", "amd64"));
        assertEquals("windows-x64", BundledDecisionModel.platform("Windows 11", "amd64"));
        assertNull(BundledDecisionModel.platform("Mac OS X", "aarch64"));
        assertNull(BundledDecisionModel.platform("Linux", "aarch64"));
    }

    /** Exercises SHA-256 verified unpacking of a real local v15 bundle when configured. */
    @Test
    void unpacksRealBundleWithVerifiedChecksumsWhenConfigured() {
        String configured = System.getProperty("plasticmemories.decisionModel",
                System.getenv("PLASTIC_MEMORIES_DECISION_MODEL"));
        assumeTrue(configured != null && !configured.isBlank(), "decision model bundle not configured");
        Path bundleRoot = Path.of(configured);
        assumeTrue(Files.isRegularFile(bundleRoot.resolve(BundledDecisionModel.MANIFEST)),
                "bundle.properties not present in decisionModel directory");
        String platform = BundledDecisionModel.platform(
                System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
        assumeTrue(platform != null, "unsupported test platform");

        Function<String, InputStream> resources = name -> {
            Path file = bundleRoot.resolve(name);
            if (!Files.isRegularFile(file)) {
                return null;
            }
            try {
                return Files.newInputStream(file);
            } catch (IOException e) {
                return null;
            }
        };

        Result first = BundledDecisionModel.install(resources, target, platform);
        assertEquals(Result.INSTALLED, first);
        assertEquals(Result.UP_TO_DATE, BundledDecisionModel.install(resources, target, platform));
        DecisionModelFiles unpacked = new DecisionModelFiles(target);
        assertTrue(unpacked.installed());
        assertTrue(unpacked.hasCoarse());
        assertTrue(unpacked.hasRoute());
        assertTrue(unpacked.natives().installed());
    }

    private static Map<String, String> files() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("model.onnx", "skills");
        files.put("coarse.onnx", "categories");
        files.put("tokenizer.json", "{}");
        files.put("native/linux-x64/libtokenizers.so", "linux");
        files.put("native/windows-x64/tokenizers.dll", "windows");
        return files;
    }

    private static Function<String, InputStream> jar(String id, Map<String, String> files) throws Exception {
        StringBuilder manifest = new StringBuilder("id=" + id + "\n");
        for (var file : files.entrySet()) {
            manifest.append("file.").append(file.getKey()).append('=').append(sha256(file.getValue())).append('\n');
        }
        String text = manifest.toString();
        return name -> name.equals(BundledDecisionModel.MANIFEST) ? stream(text)
                : files.containsKey(name) ? stream(files.get(name)) : null;
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String text) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }
}
