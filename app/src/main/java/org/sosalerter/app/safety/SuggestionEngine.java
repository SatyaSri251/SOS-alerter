package org.sosalerter.app.safety;

import android.content.Context;

import org.sosalerter.app.R;
import org.sosalerter.app.data.db.AppDatabase;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Builds situational safety tips from GPS, network, battery, timers, saved zones and the time of day. */
public final class SuggestionEngine {
    private SuggestionEngine() {}

    public enum Action { NONE, ENABLE_GPS, JOURNEY, CHECKIN, CONTACTS, OFFLINE, ZONES, FLUSH_QUEUE, FAKECALL }

    public static class Suggestion {
        public final int icon;
        public final String text;
        public final int actionLabel;
        public final Action action;
        public final boolean urgent;

        Suggestion(int icon, String text, int actionLabel, Action action, boolean urgent) {
            this.icon = icon;
            this.text = text;
            this.actionLabel = actionLabel;
            this.action = action;
            this.urgent = urgent;
        }
    }

    /** @param contactCount number of saved trusted contacts (loaded off the UI thread by the caller) */
    public static List<Suggestion> build(Context c, int contactCount, boolean highRisk) {
        List<Suggestion> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        boolean gps = DeviceStatus.isGpsEnabled(c);
        boolean online = DeviceStatus.isOnline(c);
        int battery = DeviceStatus.batteryPercent(c);
        boolean charging = DeviceStatus.isCharging(c);
        boolean journey = SafetyPrefs.isJourneyActive(c);
        long checkIn = SafetyPrefs.getCheckInEnd(c);

        if (SafetyPrefs.getPromptAt(c) > 0) {
            out.add(new Suggestion(R.drawable.ic_timer, c.getString(R.string.sg_prompt_active),
                    R.string.sg_open, journey ? Action.JOURNEY : Action.CHECKIN, true));
        }
        if (!gps) {
            out.add(new Suggestion(R.drawable.ic_gps, c.getString(R.string.sg_gps_off),
                    R.string.sg_turn_on, Action.ENABLE_GPS, true));
        }
        if (contactCount == 0) {
            out.add(new Suggestion(R.drawable.ic_group, c.getString(R.string.sg_no_contacts),
                    R.string.sg_add, Action.CONTACTS, true));
        }
        int queued = SafetyPrefs.getQueue(c).size();
        if (queued > 0) {
            out.add(new Suggestion(R.drawable.ic_share, c.getString(R.string.sg_queue, queued),
                    R.string.sg_send_now, Action.FLUSH_QUEUE, true));
        }
        if (journey && SafetyPrefs.getJourneyEta(c) < now) {
            out.add(new Suggestion(R.drawable.ic_route, c.getString(R.string.sg_journey_overdue),
                    R.string.sg_open, Action.JOURNEY, true));
        }
        if (battery >= 0 && battery <= 20 && !charging) {
            out.add(new Suggestion(R.drawable.ic_battery, c.getString(R.string.sg_battery, battery),
                    R.string.sg_offline_mode, Action.OFFLINE, battery <= 10));
        }
        if (!online) {
            out.add(new Suggestion(R.drawable.ic_wifi, c.getString(R.string.sg_offline),
                    R.string.sg_offline_mode, Action.OFFLINE, false));
        }

        double la = SafetyPrefs.getFixLat(c), lo = SafetyPrefs.getFixLng(c);
        if (!Double.isNaN(la)) {
            for (SafetyPrefs.Zone z : SafetyPrefs.getZones(c)) {
                if (!z.safe && GeoUtil.distance(la, lo, z.lat, z.lng) <= z.radius + 50) {
                    out.add(new Suggestion(R.drawable.ic_pin,
                            c.getString(R.string.sg_unsafe_zone, z.name, Ui.ago(c, z.time)),
                            R.string.sg_share_journey, Action.JOURNEY, true));
                    break;
                }
            }
        }
        if (highRisk) {
            out.add(new Suggestion(R.drawable.ic_shield, c.getString(R.string.sg_high_risk),
                    R.string.sg_share_journey, Action.JOURNEY, true));
        }

        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean night = hour >= 21 || hour < 5;
        if (night && !journey) {
            out.add(new Suggestion(R.drawable.ic_moon, c.getString(R.string.sg_night),
                    R.string.sg_share_journey, Action.JOURNEY, false));
        }
        if (!journey && checkIn == 0 && out.size() < 3) {
            out.add(new Suggestion(R.drawable.ic_timer, c.getString(R.string.sg_checkin_tip),
                    R.string.sg_start_checkin, Action.CHECKIN, false));
        }
        if (out.size() < 3) {
            out.add(new Suggestion(R.drawable.ic_phone, c.getString(R.string.sg_fakecall_tip),
                    R.string.sg_try, Action.FAKECALL, false));
        }
        return out.size() > 3 ? new ArrayList<>(out.subList(0, 3)) : out;
    }

    // tiny alias so the file does not need another import line for Ui
    private static final class Ui {
        static String ago(Context c, long t) { return org.sosalerter.app.Ui.ago(c, t); }
    }
}
