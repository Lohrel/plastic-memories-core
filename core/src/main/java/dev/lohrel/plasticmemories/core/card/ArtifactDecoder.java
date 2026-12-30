package dev.lohrel.plasticmemories.core.card;

import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.zip.CRC32;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts raw UTF-8 JSON from untrusted card/lorebook artifacts: plain JSON, PNG/APNG metadata
 * ({@code ccv3}/{@code chara}), or {@code .charx} ZIP archives.
 *
 * <p>Enforces raw size limits, cumulative decompression budgets across the whole file, keyword
 * filtering before PNG chunk inflation, CRC32 verification, strict archive path-segment checks,
 * and symlink-free file reads.
 */
public final class ArtifactDecoder {
    public static final int MAX_RAW_INPUT_BYTES = 10 * 1024 * 1024;
    public static final int MAX_DECOMPRESSED_INPUT_BYTES = 10 * 1024 * 1024;
    public static final int MAX_ARCHIVE_ENTRIES = 128;

    private static final byte[] PNG_SIGNATURE = new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    /** Container format detected when decoding an artifact. */
    public enum ContainerFormat {
        JSON,
        PNG,
        CHARX
    }

    /** Decoded JSON payload plus detected container format; redacts payload text in {@code toString()}. */
    public record DecodedArtifact(String json, ContainerFormat format) {
        public DecodedArtifact {
            if (json == null || format == null) {
                throw new IllegalArgumentException("Invalid decoded artifact.");
            }
        }

        @Override
        public String toString() {
            return "DecodedArtifact[format=" + format + ", json=<redacted length=" + json.length() + ">]";
        }
    }

    /** Checked exception carrying only a static, private-data-free reason. */
    public static final class ArtifactDecodingException extends Exception {
        public ArtifactDecodingException(String message) {
            super(message);
        }
    }

    private ArtifactDecoder() {}

    /** Reads a non-symlink file within {@link #MAX_RAW_INPUT_BYTES} and decodes its JSON payload. */
    public static DecodedArtifact decodeFile(Path file) throws ArtifactDecodingException {
        try {
            return decode(PrivateJsonFile.readBoundedBytes(file, MAX_RAW_INPUT_BYTES));
        } catch (IOException exception) {
            throw new ArtifactDecodingException("Artifact file could not be read safely.");
        }
    }

    public static DecodedArtifact decode(byte[] input) throws ArtifactDecodingException {
        if (input == null || input.length == 0 || input.length > MAX_RAW_INPUT_BYTES) {
            throw new ArtifactDecodingException("Artifact input is empty or exceeds size bound.");
        }
        if (isPng(input)) {
            return new DecodedArtifact(decodePng(input), ContainerFormat.PNG);
        }
        if (isZip(input)) {
            return new DecodedArtifact(decodeCharx(input), ContainerFormat.CHARX);
        }
        return new DecodedArtifact(decodeUtf8(input), ContainerFormat.JSON);
    }

    /** Reads one validated file from a {@code .charx} ZIP under the same entry, path, and size limits. */
    public static Optional<byte[]> readArchiveEntry(byte[] archive, String entryName) {
        if (archive == null || archive.length > MAX_RAW_INPUT_BYTES || isUnsafeArchivePath(entryName)) {
            return Optional.empty();
        }
        int entries = 0;
        long decompressed = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ARCHIVE_ENTRIES || isUnsafeArchivePath(entry.getName())) {
                    return Optional.empty();
                }
                byte[] data = readBoundedEntry(zip, MAX_DECOMPRESSED_INPUT_BYTES - decompressed);
                decompressed += data.length;
                if (!entry.isDirectory() && entryName.equals(entry.getName())) {
                    return Optional.of(data);
                }
                zip.closeEntry();
            }
        } catch (IOException | ArtifactDecodingException exception) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** Validates an archive path segment-by-segment, rejecting traversal ({@code .}, {@code ..}), backslashes, colons, and control chars. */
    public static boolean isUnsafeArchivePath(String name) {
        if (name == null || name.isBlank() || name.startsWith("/") || name.contains("\\") || name.contains(":")) {
            return true;
        }
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return true;
            }
        }
        String check = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        if (check.isEmpty()) {
            return true;
        }
        for (String segment : check.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPng(byte[] input) {
        return input != null && input.length >= PNG_SIGNATURE.length
                && Arrays.equals(PNG_SIGNATURE, Arrays.copyOf(input, PNG_SIGNATURE.length));
    }

    public static boolean isZip(byte[] input) {
        return input != null && input.length >= 2 && input[0] == 'P' && input[1] == 'K';
    }

    private static String decodePng(byte[] input) throws ArtifactDecodingException {
        int offset = PNG_SIGNATURE.length;
        String chara = null;
        String ccv3 = null;
        boolean sawIend = false;
        long[] remainingBudget = new long[] {MAX_DECOMPRESSED_INPUT_BYTES};

        while (offset < input.length) {
            if (input.length - offset < 12) {
                throw new ArtifactDecodingException("Truncated PNG chunk header.");
            }
            int length = ByteBuffer.wrap(input, offset, Integer.BYTES).getInt();
            offset += Integer.BYTES;
            if (length < 0 || length > input.length - offset - 8) {
                throw new ArtifactDecodingException("Invalid PNG chunk length.");
            }
            int typeOffset = offset;
            offset += 4;
            int dataOffset = offset;
            offset += length;
            long suppliedCrc = Integer.toUnsignedLong(ByteBuffer.wrap(input, offset, Integer.BYTES).getInt());
            offset += Integer.BYTES;

            CRC32 crc = new CRC32();
            crc.update(input, typeOffset, 4);
            crc.update(input, dataOffset, length);
            if (crc.getValue() != suppliedCrc) {
                throw new ArtifactDecodingException("PNG chunk CRC mismatch.");
            }

            String typeName = new String(input, typeOffset, 4, StandardCharsets.ISO_8859_1);
            if ("tEXt".equals(typeName)) {
                Optional<String[]> text = textChunk(Arrays.copyOfRange(input, dataOffset, dataOffset + length), remainingBudget);
                if (text.isPresent()) {
                    if ("chara".equals(text.get()[0])) {
                        chara = text.get()[1];
                    } else if ("ccv3".equals(text.get()[0])) {
                        ccv3 = text.get()[1];
                    }
                }
            } else if ("zTXt".equals(typeName)) {
                Optional<String[]> text = compressedTextChunk(Arrays.copyOfRange(input, dataOffset, dataOffset + length), remainingBudget);
                if (text.isPresent()) {
                    if ("chara".equals(text.get()[0])) {
                        chara = text.get()[1];
                    } else if ("ccv3".equals(text.get()[0])) {
                        ccv3 = text.get()[1];
                    }
                }
            } else if ("iTXt".equals(typeName)) {
                Optional<String[]> text = internationalTextChunk(Arrays.copyOfRange(input, dataOffset, dataOffset + length), remainingBudget);
                if (text.isPresent()) {
                    if ("chara".equals(text.get()[0])) {
                        chara = text.get()[1];
                    } else if ("ccv3".equals(text.get()[0])) {
                        ccv3 = text.get()[1];
                    }
                }
            } else if ("IEND".equals(typeName)) {
                if (length != 0 || offset != input.length) {
                    throw new ArtifactDecodingException("Invalid PNG IEND chunk.");
                }
                sawIend = true;
                break;
            }
        }
        if (!sawIend || (ccv3 == null && chara == null)) {
            throw new ArtifactDecodingException("PNG missing card metadata or IEND.");
        }
        return decodeMetadataPayload(ccv3 != null ? ccv3 : chara);
    }

    private static String decodeCharx(byte[] input) throws ArtifactDecodingException {
        String card = null;
        int entries = 0;
        long decompressed = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(input), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ARCHIVE_ENTRIES || isUnsafeArchivePath(entry.getName())) {
                    throw new ArtifactDecodingException("Archive exceeds entry limit or contains unsafe path.");
                }
                byte[] data = readBoundedEntry(zip, MAX_DECOMPRESSED_INPUT_BYTES - decompressed);
                decompressed += data.length;
                if (decompressed > MAX_DECOMPRESSED_INPUT_BYTES) {
                    throw new ArtifactDecodingException("Archive exceeds cumulative decompression budget.");
                }
                if (!entry.isDirectory() && "card.json".equals(entry.getName())) {
                    if (card != null) {
                        throw new ArtifactDecodingException("Duplicate card.json in archive.");
                    }
                    card = decodeUtf8(data);
                }
                zip.closeEntry();
            }
        } catch (IOException exception) {
            throw new ArtifactDecodingException("Invalid .charx archive.");
        }
        if (card == null) {
            throw new ArtifactDecodingException("Archive does not contain card.json.");
        }
        return card;
    }

    private static boolean isCardKeyword(String keyword) {
        return "chara".equals(keyword) || "ccv3".equals(keyword);
    }

    private static Optional<String[]> textChunk(byte[] data, long[] remainingBudget)
            throws ArtifactDecodingException {
        int separator = indexOfNull(data, 0);
        if (separator <= 0) {
            throw new ArtifactDecodingException("Malformed PNG tEXt chunk.");
        }
        String keyword = new String(data, 0, separator, StandardCharsets.ISO_8859_1);
        if (!isCardKeyword(keyword)) {
            return Optional.empty();
        }
        int payloadLength = data.length - separator - 1;
        consumeBudget(remainingBudget, payloadLength);
        return Optional.of(new String[] {
            keyword,
            new String(data, separator + 1, payloadLength, StandardCharsets.ISO_8859_1)
        });
    }

    private static Optional<String[]> compressedTextChunk(byte[] data, long[] remainingBudget)
            throws ArtifactDecodingException {
        int separator = indexOfNull(data, 0);
        if (separator <= 0 || separator + 2 > data.length || data[separator + 1] != 0) {
            throw new ArtifactDecodingException("Malformed PNG zTXt chunk.");
        }
        String keyword = new String(data, 0, separator, StandardCharsets.ISO_8859_1);
        // Check keyword BEFORE decompressing so unrelated compressed chunks never spend inflation budget.
        if (!isCardKeyword(keyword)) {
            return Optional.empty();
        }
        byte[] inflated = decompress(data, separator + 2, remainingBudget);
        return Optional.of(new String[] {keyword, new String(inflated, StandardCharsets.ISO_8859_1)});
    }

    private static Optional<String[]> internationalTextChunk(byte[] data, long[] remainingBudget)
            throws ArtifactDecodingException {
        int keywordEnd = indexOfNull(data, 0);
        if (keywordEnd <= 0 || keywordEnd + 3 > data.length) {
            throw new ArtifactDecodingException("Malformed PNG iTXt chunk.");
        }
        int compressionFlag = Byte.toUnsignedInt(data[keywordEnd + 1]);
        int compressionMethod = Byte.toUnsignedInt(data[keywordEnd + 2]);
        if ((compressionFlag != 0 && compressionFlag != 1) || (compressionFlag == 1 && compressionMethod != 0)) {
            throw new ArtifactDecodingException("Unsupported PNG iTXt compression.");
        }
        int languageEnd = indexOfNull(data, keywordEnd + 3);
        if (languageEnd < 0) {
            throw new ArtifactDecodingException("Malformed PNG iTXt language tag.");
        }
        int translatedEnd = indexOfNull(data, languageEnd + 1);
        if (translatedEnd < 0) {
            throw new ArtifactDecodingException("Malformed PNG iTXt translated keyword.");
        }
        String keyword = new String(data, 0, keywordEnd, StandardCharsets.ISO_8859_1);
        if (!isCardKeyword(keyword)) {
            return Optional.empty();
        }
        byte[] text = Arrays.copyOfRange(data, translatedEnd + 1, data.length);
        byte[] decoded;
        if (compressionFlag == 1) {
            decoded = decompress(text, 0, remainingBudget);
        } else {
            consumeBudget(remainingBudget, text.length);
            decoded = text;
        }
        return Optional.of(new String[] {keyword, decodeUtf8(decoded)});
    }

    private static void consumeBudget(long[] remainingBudget, long bytes) throws ArtifactDecodingException {
        if (bytes > remainingBudget[0]) {
            throw new ArtifactDecodingException("PNG metadata exceeds cumulative size budget.");
        }
        remainingBudget[0] -= bytes;
    }

    private static byte[] decompress(byte[] data, int offset, long[] remainingBudget) throws ArtifactDecodingException {
        try (InflaterInputStream inflater = new InflaterInputStream(
                new ByteArrayInputStream(data, offset, data.length - offset))) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = inflater.read(buffer)) >= 0) {
                if (read > remainingBudget[0]) {
                    throw new ArtifactDecodingException("PNG chunk exceeds cumulative decompression budget.");
                }
                remainingBudget[0] -= read;
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (IOException exception) {
            throw new ArtifactDecodingException("Corrupt compressed PNG metadata.");
        }
    }

    private static byte[] readBoundedEntry(ZipInputStream input, long remaining)
            throws IOException, ArtifactDecodingException {
        if (remaining < 0) {
            throw new ArtifactDecodingException("Archive exceeds cumulative decompression budget.");
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) >= 0) {
            if (read > remaining - output.size()) {
                throw new ArtifactDecodingException("Archive exceeds cumulative decompression budget.");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String decodeMetadataPayload(String metadata) throws ArtifactDecodingException {
        String trimmed = metadata.strip();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return trimmed;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(trimmed);
            if (decoded.length > MAX_DECOMPRESSED_INPUT_BYTES) {
                throw new ArtifactDecodingException("Decoded metadata exceeds size bound.");
            }
            return decodeUtf8(decoded);
        } catch (IllegalArgumentException exception) {
            throw new ArtifactDecodingException("Invalid base64 card metadata.");
        }
    }

    private static String decodeUtf8(byte[] bytes) throws ArtifactDecodingException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw new ArtifactDecodingException("Artifact payload is not valid UTF-8.");
        }
    }

    private static int indexOfNull(byte[] data, int start) {
        for (int index = start; index < data.length; index++) {
            if (data[index] == 0) {
                return index;
            }
        }
        return -1;
    }
}
