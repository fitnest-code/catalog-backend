package az.fitnest.catalog.util;

import az.fitnest.catalog.exception.BadRequestException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Arrays;

/**
 * Checks an uploaded service icon by its bytes, never by the name or type the browser claims.
 * Only PNG and WEBP: SVG can carry script, and the stream endpoint serves files from the API's own origin.
 */
public final class ServiceIconValidator {

    public static final int MAX_BYTES = 200 * 1024;
    private static final int MIN_SIDE = 24;
    private static final int MAX_SIDE = 1024;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private ServiceIconValidator() {
    }

    /** The icon re-wrapped with a safe name and the type its bytes prove; throws on anything else. */
    public static MultipartFile validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("error.file_empty");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BadRequestException("error.icon_too_large");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BadRequestException("error.file_validation_failed");
        }
        if (bytes.length > MAX_BYTES) {
            throw new BadRequestException("error.icon_too_large");
        }
        if (isPng(bytes)) {
            checkSize(bytes);
            return new ByteArrayMultipartFile(bytes, "file", "icon.png", "image/png");
        }
        if (isWebp(bytes)) {
            checkWebpSize(bytes);
            return new ByteArrayMultipartFile(bytes, "file", "icon.webp", "image/webp");
        }
        throw new BadRequestException("error.icon_invalid_type");
    }

    static boolean isPng(byte[] b) {
        return b.length > PNG.length && Arrays.equals(Arrays.copyOf(b, PNG.length), PNG);
    }

    static boolean isWebp(byte[] b) {
        return b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
    }

    /** Width and height from the PNG header (IHDR); the image is never decoded, so a tiny file cannot claim huge pixels. */
    private static void checkSize(byte[] b) {
        boolean ihdr = b.length >= 24 && b[12] == 'I' && b[13] == 'H' && b[14] == 'D' && b[15] == 'R';
        if (!ihdr) {
            throw new BadRequestException("error.icon_invalid_type");
        }
        long w = readUint32(b, 16);
        long h = readUint32(b, 20);
        if (w < MIN_SIDE || h < MIN_SIDE || w > MAX_SIDE || h > MAX_SIDE) {
            throw new BadRequestException("error.icon_bad_size");
        }
    }

    /**
     * Width and height from the WEBP header, by chunk kind (VP8 lossy, VP8L lossless, VP8X extended).
     * A small file can still claim 16383x16383 pixels, so this is checked like PNG, without decoding.
     */
    private static void checkWebpSize(byte[] b) {
        long riffSize = (b[4] & 0xFFL) | ((b[5] & 0xFFL) << 8) | ((b[6] & 0xFFL) << 16) | ((b[7] & 0xFFL) << 24);
        if (b.length < 30 || riffSize + 8 > b.length) {
            throw new BadRequestException("error.icon_invalid_type");
        }
        String chunk = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
        long w;
        long h;
        switch (chunk) {
            case "VP8 " -> {
                w = ((b[26] & 0xFF) | ((b[27] & 0xFF) << 8)) & 0x3FFF;
                h = ((b[28] & 0xFF) | ((b[29] & 0xFF) << 8)) & 0x3FFF;
            }
            case "VP8L" -> {
                long bits = (b[21] & 0xFFL) | ((b[22] & 0xFFL) << 8) | ((b[23] & 0xFFL) << 16) | ((b[24] & 0xFFL) << 24);
                w = (bits & 0x3FFF) + 1;
                h = ((bits >> 14) & 0x3FFF) + 1;
            }
            case "VP8X" -> {
                w = ((b[24] & 0xFFL) | ((b[25] & 0xFFL) << 8) | ((b[26] & 0xFFL) << 16)) + 1;
                h = ((b[27] & 0xFFL) | ((b[28] & 0xFFL) << 8) | ((b[29] & 0xFFL) << 16)) + 1;
            }
            default -> throw new BadRequestException("error.icon_invalid_type");
        }
        if (w < MIN_SIDE || h < MIN_SIDE || w > MAX_SIDE || h > MAX_SIDE) {
            throw new BadRequestException("error.icon_bad_size");
        }
    }

    private static long readUint32(byte[] b, int at) {
        return ((b[at] & 0xFFL) << 24) | ((b[at + 1] & 0xFFL) << 16) | ((b[at + 2] & 0xFFL) << 8) | (b[at + 3] & 0xFFL);
    }
}
