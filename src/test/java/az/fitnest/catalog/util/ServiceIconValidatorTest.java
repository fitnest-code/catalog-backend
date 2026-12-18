package az.fitnest.catalog.util;

import az.fitnest.catalog.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.ByteBuffer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceIconValidatorTest {

    private static byte[] png(int w, int h) {
        return ByteBuffer.allocate(64)
                .put(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'})
                .putInt(w).putInt(h).array();
    }

    private static MockMultipartFile upload(byte[] bytes, String name, String type) {
        return new MockMultipartFile("file", name, type, bytes);
    }

    @Test
    void acceptsPngAndWebpByTheirBytes() {
        var png = ServiceIconValidator.validate(upload(png(96, 96), "x.svg", "image/svg+xml"));
        assertThat(png.getContentType()).isEqualTo("image/png");
        assertThat(png.getOriginalFilename()).isEqualTo("icon.png");

        assertThat(ServiceIconValidator.validate(upload(webpX(96, 96), "a.webp", "image/webp")).getContentType()).isEqualTo("image/webp");
    }

    /** An extended (VP8X) WEBP header claiming the given size. */
    private static byte[] webpX(int w, int h) {
        ByteBuffer b = ByteBuffer.allocate(40).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(32).put("WEBPVP8X".getBytes()).putInt(10).putInt(0);
        b.put((byte) (w - 1)).put((byte) ((w - 1) >> 8)).put((byte) ((w - 1) >> 16));
        b.put((byte) (h - 1)).put((byte) ((h - 1) >> 8)).put((byte) ((h - 1) >> 16));
        return b.array();
    }

    @Test
    void rejectsHugeOrBrokenWebp() {
        assertThatThrownBy(() -> ServiceIconValidator.validate(upload(webpX(16383, 16383), "a.webp", "image/webp")))
                .hasMessageContaining("icon_bad_size");
        byte[] fake = "RIFF\0\0\0\0WEBPJUNK.................".getBytes();
        assertThatThrownBy(() -> ServiceIconValidator.validate(upload(fake, "a.webp", "image/webp")))
                .hasMessageContaining("icon_invalid_type");
    }

    @Test
    void rejectsSvgOversizeAndOddDimensions() {
        byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes();
        assertThatThrownBy(() -> ServiceIconValidator.validate(upload(svg, "a.png", "image/png")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("icon_invalid_type");
        assertThatThrownBy(() -> ServiceIconValidator.validate(upload(new byte[ServiceIconValidator.MAX_BYTES + 1], "a.png", "image/png")))
                .hasMessageContaining("icon_too_large");
        assertThatThrownBy(() -> ServiceIconValidator.validate(upload(png(60000, 60000), "a.png", "image/png")))
                .hasMessageContaining("icon_bad_size");
        assertThatThrownBy(() -> ServiceIconValidator.validate(upload(png(8, 8), "a.png", "image/png")))
                .hasMessageContaining("icon_bad_size");
    }
}
