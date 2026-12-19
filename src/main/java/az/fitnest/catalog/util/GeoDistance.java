package az.fitnest.catalog.util;

public final class GeoDistance {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double EARTH_RADIUS_M = 6_371_000.0;

    /** Maximum allowed distance between user and gym for QR entrance check-in. */
    public static final double MAX_ENTRANCE_DISTANCE_METERS = 200.0; // indoor GPS often drifts past 50 m (product decision 2026-12-19)

    private GeoDistance() {
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lng2 - lng1);
        double a = Math.sin(latDistance / 2.0) * Math.sin(latDistance / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2.0) * Math.sin(lonDistance / 2.0);
        return EARTH_RADIUS_KM * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    public static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lng2 - lng1);
        double a = Math.sin(latDistance / 2.0) * Math.sin(latDistance / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2.0) * Math.sin(lonDistance / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    public static Double roundedKm(Double userLat, Double userLng, Double gymLat, Double gymLng) {
        if (userLat == null || userLng == null || gymLat == null || gymLng == null) {
            return null;
        }
        return Math.round(haversineKm(userLat, userLng, gymLat, gymLng) * 10.0) / 10.0;
    }

    public static boolean isWithinEntranceRadius(Double userLat, Double userLng, Double gymLat, Double gymLng) {
        Double meters = distanceMeters(userLat, userLng, gymLat, gymLng);
        return meters != null && meters <= MAX_ENTRANCE_DISTANCE_METERS;
    }

    public static Double distanceMeters(Double userLat, Double userLng, Double gymLat, Double gymLng) {
        if (!isValidCoordinate(userLat, userLng) || !isValidCoordinate(gymLat, gymLng)) {
            return null;
        }
        return haversineMeters(userLat, userLng, gymLat, gymLng);
    }

    public static boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0;
    }
}
