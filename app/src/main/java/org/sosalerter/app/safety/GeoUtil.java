package org.sosalerter.app.safety;

import android.location.Location;

public final class GeoUtil {
    private GeoUtil() {}

    public static double distance(double lat1, double lng1, double lat2, double lng2) {
        float[] r = new float[1];
        Location.distanceBetween(lat1, lng1, lat2, lng2, r);
        return r[0];
    }

    /** Shortest distance (metres) from point P to the segment A-B using a local flat projection. */
    public static double distanceToSegment(double pLat, double pLng, double aLat, double aLng,
                                           double bLat, double bLng) {
        double kLat = 111_320.0;
        double kLng = 111_320.0 * Math.cos(Math.toRadians(aLat));
        double px = (pLng - aLng) * kLng, py = (pLat - aLat) * kLat;
        double bx = (bLng - aLng) * kLng, by = (bLat - aLat) * kLat;
        double len2 = bx * bx + by * by;
        if (len2 < 1e-6) return Math.hypot(px, py);
        double t = Math.max(0, Math.min(1, (px * bx + py * by) / len2));
        return Math.hypot(px - t * bx, py - t * by);
    }

    /** Parses "lat,lng" input; returns null when it is not a coordinate pair. */
    public static double[] parseLatLng(String s) {
        if (s == null) return null;
        String[] p = s.trim().split("\\s*,\\s*");
        if (p.length != 2) return null;
        try {
            double la = Double.parseDouble(p[0]);
            double lo = Double.parseDouble(p[1]);
            if (la < -90 || la > 90 || lo < -180 || lo > 180) return null;
            return new double[]{la, lo};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
