package az.fitnest.catalog.util;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlatformUtilTest {

    @ParameterizedTest
    @CsvSource({
            "okhttp/4.12.0, Android",
            "Mozilla/5.0 (Linux; Android 15; Pixel 9), Android",
            "FitNest/12 CFNetwork/3826.500.111 Darwin/25.0.0, iOS",
            "FitNest/2.2 (az.fitnest; build:12; iOS 26.0.0) Alamofire/5.10.2, iOS",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7), macOS",
            "curl/8.7.1, Web/Other"
    })
    void tellsThePhoneFromTheUserAgent(String userAgent, String platform) {
        assertEquals(platform, PlatformUtil.detectPlatform(userAgent));
    }
}
