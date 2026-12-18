package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.FileStorageService;
import az.fitnest.catalog.util.ByteArrayMultipartFile;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GymQrCodeServiceImpl implements az.fitnest.catalog.service.GymQrCodeService {

    private final GymRepository gymRepository;
    private final FileStorageService fileStorageService;

    @Async("qrcodeExecutor")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void generateAndSaveQrCode(Long gymId) {
        generateAndSaveQrCodeInternal(gymId, false);
    }

    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public String generateAndSaveQrCodeSync(Long gymId) {
        return generateAndSaveQrCodeInternal(gymId, true);
    }

    private String generateAndSaveQrCodeInternal(Long gymId, boolean forceRegenerate) {
        Gym gym = gymRepository.findById(gymId).orElseThrow(() -> new RuntimeException("Gym not found: " + gymId));
        String expectedToken = gymId.toString();

        if (!forceRegenerate && gym.getQrCodeValue() != null && gym.getQrCodeValue().equals(expectedToken)
                && gym.getQrCodeUrl() != null
                && !gym.getQrCodeUrl().contains("/qr") && !gym.getQrCodeUrl().contains("PENDING")) {
            return gym.getQrCodeUrl();
        }

        try {
            String secureToken = expectedToken;

            byte[] pngData = az.fitnest.catalog.util.GymQrPng.of(gymId);

            String filename = "qr_" + UUID.randomUUID() + ".png";
            ByteArrayMultipartFile multipartFile = new ByteArrayMultipartFile(
                    pngData,
                    "qr_code",
                    filename,
                    "image/png"
            );

            String url = fileStorageService.saveFile(multipartFile, "/gyms/qrs");

            gym.setQrCodeUrl(url);
            gym.setQrCodeValue(secureToken);
            gym.setQrCodeToken(secureToken);
            gymRepository.save(gym);
            return url;

        } catch (Exception e) {
            String fallbackUrl = "/api/v1/gyms/" + gym.getId() + "/qr";
            gym.setQrCodeUrl(fallbackUrl);
            if (gym.getQrCodeToken() == null) {
                gym.setQrCodeToken("PENDING_" + UUID.randomUUID());
            }
            gymRepository.save(gym);
            return fallbackUrl;
        }
    }
}
