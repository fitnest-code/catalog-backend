package az.fitnest.catalog.landing;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LandingImageOutputTest {

    private static String type(byte[] bytes) {
        return LandingImageOutput.imageType(bytes, 0, bytes.length);
    }

    private static String type(String text) {
        return type(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void recognisesPicturesByTheirFirstBytes() {
        assertEquals("image/png", type(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}));
        assertEquals("image/jpeg", type(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}));
        assertEquals("image/webp", type("RIFF\0\0\0\0WEBPVP8 "));
        assertEquals("image/svg+xml", type("<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\"/>"));
    }

    @Test
    void refusesWebPagesAndUnknownBytes() {
        assertNull(type("<!DOCTYPE html><html><body><svg></svg><script>alert(1)</script></body></html>"));
        assertNull(type("<html><script>alert(1)</script></html>"));
        assertNull(type("plain text"));
    }
}
