package az.fitnest.catalog.util;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/** The gym entrance QR image. The code encodes only the gym id (what the app scans), so it is drawn on demand. */
public final class GymQrPng {

    public static final int SIZE = 500;

    private GymQrPng() {
    }

    public static byte[] of(long gymId) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            MatrixToImageWriter.writeToStream(
                    new QRCodeWriter().encode(Long.toString(gymId), BarcodeFormat.QR_CODE, SIZE, SIZE), "PNG", out);
            return out.toByteArray();
        } catch (WriterException e) {
            throw new IllegalStateException("QR encoding failed for gym " + gymId, e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
