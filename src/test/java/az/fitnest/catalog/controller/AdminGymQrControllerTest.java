package az.fitnest.catalog.controller;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AdminGymQrControllerTest {

    @Test
    void thePngScansAsTheGymIdTheAppExpects() throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(az.fitnest.catalog.util.GymQrPng.of(39)));

        assertEquals(az.fitnest.catalog.util.GymQrPng.SIZE, image.getWidth());
        String scanned = new QRCodeReader()
                .decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image))))
                .getText();
        assertEquals("39", scanned);
    }
}
