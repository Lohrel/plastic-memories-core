package dev.lohrel.plasticmemories.core.card;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ArtifactDecoderTest {

    private static final byte[] PNG_SIG = new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    @Test
    void decodesPlainJsonAndRedactsDecodedArtifactToString() throws Exception {
        String secret = "{\"name\":\"Seraphina\",\"description\":\"Secret castle vault\"}";
        ArtifactDecoder.DecodedArtifact decoded = ArtifactDecoder.decode(secret.getBytes(StandardCharsets.UTF_8));

        assertEquals(ArtifactDecoder.ContainerFormat.JSON, decoded.format());
        assertEquals(secret, decoded.json());
        assertFalse(decoded.toString().contains("Secret castle vault"));
        assertTrue(decoded.toString().contains("JSON"));
    }

    @Test
    void decodesPngWithCcv3PrecedenceAndSkipsUnrelatedCompressedChunksBeforeInflation() throws Exception {
        String charaJson = "{\"name\":\"Old\"}";
        String ccv3Json = "{\"spec\":\"chara_card_v3\",\"data\":{\"name\":\"New\"}}";
        byte[] unrelatedHugeCompressed = deflate(new byte[ArtifactDecoder.MAX_DECOMPRESSED_INPUT_BYTES + 1024]);
        byte[] png = buildPng(
                ztxtChunk("unrelated", unrelatedHugeCompressed),
                textChunk("chara", Base64.getEncoder().encodeToString(charaJson.getBytes(StandardCharsets.UTF_8))),
                itxtChunk("ccv3", Base64.getEncoder().encodeToString(ccv3Json.getBytes(StandardCharsets.UTF_8)), true));

        ArtifactDecoder.DecodedArtifact decoded = ArtifactDecoder.decode(png);
        assertEquals(ArtifactDecoder.ContainerFormat.PNG, decoded.format());
        assertEquals(ccv3Json, decoded.json());
    }

    @Test
    void rejectsPngCumulativeDecompressionBombAndCorruptCrc() throws Exception {
        // Two compressed card chunks that each fit individually under 10 MB, but exceed 10 MB cumulatively.
        byte[] sixMb = deflate(new byte[6 * 1024 * 1024]);
        byte[] bomb = buildPng(ztxtChunk("chara", sixMb), ztxtChunk("ccv3", sixMb));
        assertThrows(ArtifactDecoder.ArtifactDecodingException.class, () -> ArtifactDecoder.decode(bomb));

        // Uncompressed tEXt (6 MB) + compressed zTXt (6 MB) also exceeds the 10 MB cumulative cap.
        String sixMbText = "a".repeat(6 * 1024 * 1024);
        byte[] mixedBomb = buildPng(textChunk("chara", sixMbText), ztxtChunk("ccv3", sixMb));
        assertThrows(ArtifactDecoder.ArtifactDecodingException.class, () -> ArtifactDecoder.decode(mixedBomb));

        byte[] valid = buildPng(textChunk("chara", "{\"name\":\"Ok\"}"));
        valid[valid.length - 15] ^= 0x01; // flip a bit inside the tEXt chunk to break CRC32
        assertThrows(ArtifactDecoder.ArtifactDecodingException.class, () -> ArtifactDecoder.decode(valid));
    }

    @Test
    void decodesCharxArchiveReadsPortraitAndRejectsUnsafePaths() throws Exception {
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("a/.."));
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("../card.json"));
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("a/../b"));
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("/abs/path"));
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("a\\b"));
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("C:card.json"));
        assertTrue(ArtifactDecoder.isUnsafeArchivePath("bad\u0000name"));
        assertFalse(ArtifactDecoder.isUnsafeArchivePath("assets/icon/main.png"));

        byte[] portraitBytes = new byte[] {1, 2, 3, 4};
        byte[] validZip = buildZip(
                new String[] {"card.json", "assets/icon/main.png"},
                new byte[][] {"{\"name\":\"Lira\"}".getBytes(StandardCharsets.UTF_8), portraitBytes});
        ArtifactDecoder.DecodedArtifact decoded = ArtifactDecoder.decode(validZip);
        assertEquals(ArtifactDecoder.ContainerFormat.CHARX, decoded.format());
        assertEquals("{\"name\":\"Lira\"}", decoded.json());
        assertArrayEquals(portraitBytes, ArtifactDecoder.readArchiveEntry(validZip, "assets/icon/main.png").orElseThrow());
        assertEquals(Optional.empty(), ArtifactDecoder.readArchiveEntry(validZip, "a/.."));

        byte[] traversalZip = buildZip(
                new String[] {"card.json", "sub/.."},
                new byte[][] {"{\"name\":\"Bad\"}".getBytes(StandardCharsets.UTF_8), new byte[0]});
        assertThrows(ArtifactDecoder.ArtifactDecodingException.class, () -> ArtifactDecoder.decode(traversalZip));
    }

    @Test
    void decodeFileRejectsSymlinks(@TempDir Path tempDir) throws Exception {
        Path outside = Files.writeString(tempDir.resolve("outside.json"), "{\"name\":\"Outside\"}");
        Path link = Files.createSymbolicLink(tempDir.resolve("link.json"), outside);

        assertThrows(ArtifactDecoder.ArtifactDecodingException.class, () -> ArtifactDecoder.decodeFile(link));
    }

    private static byte[] buildPng(byte[]... chunks) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PNG_SIG);
        for (byte[] chunk : chunks) {
            out.write(chunk);
        }
        out.write(chunk("IEND", new byte[0]));
        return out.toByteArray();
    }

    private static byte[] textChunk(String keyword, String value) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(keyword.getBytes(StandardCharsets.ISO_8859_1));
        data.write(0);
        data.write(value.getBytes(StandardCharsets.ISO_8859_1));
        return chunk("tEXt", data.toByteArray());
    }

    private static byte[] ztxtChunk(String keyword, byte[] compressed) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(keyword.getBytes(StandardCharsets.ISO_8859_1));
        data.write(0);
        data.write(0);
        data.write(compressed);
        return chunk("zTXt", data.toByteArray());
    }

    private static byte[] itxtChunk(String keyword, String value, boolean compressed) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(keyword.getBytes(StandardCharsets.ISO_8859_1));
        data.write(0);
        data.write(compressed ? 1 : 0);
        data.write(0);
        data.write(0); // empty language tag
        data.write(0); // empty translated keyword
        byte[] raw = value.getBytes(StandardCharsets.UTF_8);
        data.write(compressed ? deflate(raw) : raw);
        return chunk("iTXt", data.toByteArray());
    }

    private static byte[] chunk(String type, byte[] data) throws IOException {
        byte[] typeBytes = type.getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(ByteBuffer.allocate(4).putInt(data.length).array());
        out.write(typeBytes);
        out.write(data);
        out.write(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(out)) {
            deflater.write(raw);
        }
        return out.toByteArray();
    }

    private static byte[] buildZip(String[] names, byte[][] payloads) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (int i = 0; i < names.length; i++) {
                zip.putNextEntry(new ZipEntry(names[i]));
                zip.write(payloads[i]);
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
