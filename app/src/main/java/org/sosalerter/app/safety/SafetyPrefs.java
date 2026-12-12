package org.sosalerter.app.safety;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Central storage for all SafeLine feature state (language, theme, journeys, check-ins,
 * safety zones, offline queue, activity log, contact permissions / response status).
 * Backed by SharedPreferences + small JSON documents so no database migration is needed.
 */
public final class SafetyPrefs {

    private SafetyPrefs() {}

    private static final String FILE = "safeline_prefs";

    public static final int PERM_SOS = 1;
    public static final int PERM_JOURNEY = 2;
    public static final int PERM_CHECKIN = 4;
    public static final int PERM_ALL = 7;

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    public static final String EV_SOS = "SOS";
    public static final String EV_JOURNEY = "JOURNEY";
    public static final String EV_CHECKIN = "CHECKIN";
    public static final String EV_DEVIATION = "DEVIATION";
    public static final String EV_FAKECALL = "FAKECALL";
    public static final String EV_ALERT = "ALERT";
    public static final String EV_QUEUE = "QUEUE";
    public static final String EV_ZONE = "ZONE";

    public static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- language / theme
    public static String getLang(Context c) { return sp(c).getString("lang", "en"); }
    public static void setLang(Context c, String lang) { sp(c).edit().putString("lang", lang).apply(); }

    public static int getTheme(Context c) { return sp(c).getInt("theme", THEME_LIGHT); }
    public static void setTheme(Context c, int mode) { sp(c).edit().putInt("theme", mode).apply(); }

    // ---------------------------------------------------------------- contacts meta
    public static int getPerms(Context c, int contactId) {
        return sp(c).getInt("perm_" + contactId, PERM_ALL);
    }
    public static void setPerms(Context c, int contactId, int perms) {
        sp(c).edit().putInt("perm_" + contactId, perms).apply();
    }
    public static boolean allows(Context c, int contactId, int perm) {
        return (getPerms(c, contactId) & perm) != 0;
    }

    /** Response status keys: NONE, SENT, DELIVERED, RESPONDED, CALLING, FAILED */
    public static void setResponse(Context c, String phone, String status) {
        String key = "resp_" + normalize(phone);
        sp(c).edit().putString(key, status).putLong(key + "_t", System.currentTimeMillis()).apply();
    }
    public static String getResponse(Context c, String phone) {
        return sp(c).getString("resp_" + normalize(phone), "NONE");
    }
    public static long getResponseTime(Context c, String phone) {
        return sp(c).getLong("resp_" + normalize(phone) + "_t", 0L);
    }
    public static void clearResponses(Context c, List<String> phones) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String p : phones) {
            e.remove("resp_" + normalize(p));
            e.remove("resp_" + normalize(p) + "_t");
        }
        e.apply();
    }

    /** Keeps only the last 10 digits so "+91 98765 43210" matches "9876543210". */
    public static String normalize(String phone) {
        if (phone == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char ch : phone.toCharArray()) if (Character.isDigit(ch)) sb.append(ch);
        String s = sb.toString();
        return s.length() > 10 ? s.substring(s.length() - 10) : s;
    }

    // ---------------------------------------------------------------- activity log
    public static class Event {
        public long time; public String type; public String title; public String detail;
    }

    public static synchronized void addEvent(Context c, String type, String title, String detail) {
        try {
            JSONArray arr = new JSONArray(sp(c).getString("events", "[]"));
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("ty", type);
            o.put("ti", title);
            o.put("d", detail == null ? "" : detail);
            JSONArray out = new JSONArray();
            out.put(o);
            for (int i = 0; i < arr.length() && out.length() < 300; i++) out.put(arr.get(i));
            sp(c).edit().putString("events", out.toString()).apply();
        } catch (JSONException ignored) {}
    }

    public static List<Event> getEvents(Context c) {
        List<Event> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(c).getString("events", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Event e = new Event();
                e.time = o.optLong("t");
                e.type = o.optString("ty");
                e.title = o.optString("ti");
                e.detail = o.optString("d");
                list.add(e);
            }
        } catch (JSONException ignored) {}
        return list;
    }

    public static void clearEvents(Context c) { sp(c).edit().remove("events").apply(); }

    // ---------------------------------------------------------------- safety zones
    public static class Zone {
        public long id; public String name; public boolean safe;
        public double lat, lng; public int radius; public String note; public long time;
    }

    public static List<Zone> getZones(Context c) {
        List<Zone> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(c).getString("zones", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Zone z = new Zone();
                z.id = o.optLong("id");
                z.name = o.optString("n");
                z.safe = o.optBoolean("s", true);
                z.lat = o.optDouble("la");
                z.lng = o.optDouble("lo");
                z.radius = o.optInt("r", 150);
                z.note = o.optString("no");
                z.time = o.optLong("t");
                list.add(z);
            }
        } catch (JSONException ignored) {}
        return list;
    }

    public static void addZone(Context c, Zone z) {
        List<Zone> zones = getZones(c);
        z.id = System.currentTimeMillis();
        zones.add(0, z);
        saveZones(c, zones);
    }

    public static void removeZone(Context c, long id) {
        List<Zone> zones = getZones(c);
        for (int i = 0; i < zones.size(); i++) {
            if (zones.get(i).id == id) { zones.remove(i); break; }
        }
        saveZones(c, zones);
    }

    private static void saveZones(Context c, List<Zone> zones) {
        JSONArray arr = new JSONArray();
        try {
            for (Zone z : zones) {
                JSONObject o = new JSONObject();
                o.put("id", z.id); o.put("n", z.name); o.put("s", z.safe);
                o.put("la", z.lat); o.put("lo", z.lng); o.put("r", z.radius);
                o.put("no", z.note == null ? "" : z.note); o.put("t", z.time);
                arr.put(o);
            }
        } catch (JSONException ignored) {}
        sp(c).edit().putString("zones", arr.toString()).apply();
    }

    // ---------------------------------------------------------------- offline queue
    public static class Queued {
        public long id; public String message; public List<String> phones = new ArrayList<>(); public long time;
    }

    public static synchronized void enqueue(Context c, String message, List<String> phones) {
        try {
            JSONArray arr = new JSONArray(sp(c).getString("queue", "[]"));
            JSONObject o = new JSONObject();
            o.put("id", System.currentTimeMillis());
            o.put("m", message);
            o.put("p", new JSONArray(phones));
            o.put("t", System.currentTimeMillis());
            arr.put(o);
            sp(c).edit().putString("queue", arr.toString()).apply();
        } catch (JSONException ignored) {}
    }

    public static List<Queued> getQueue(Context c) {
        List<Queued> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(c).getString("queue", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Queued q = new Queued();
                q.id = o.optLong("id");
                q.message = o.optString("m");
                q.time = o.optLong("t");
                JSONArray p = o.optJSONArray("p");
                if (p != null) for (int j = 0; j < p.length(); j++) q.phones.add(p.optString(j));
                list.add(q);
            }
        } catch (JSONException ignored) {}
        return list;
    }

    public static void clearQueue(Context c) { sp(c).edit().remove("queue").apply(); }

    // ---------------------------------------------------------------- check-in + prompts
    public static long getCheckInEnd(Context c) { return sp(c).getLong("ci_end", 0L); }
    public static long getCheckInTotal(Context c) { return sp(c).getLong("ci_total", 0L); }
    public static void setCheckIn(Context c, long end, long total) {
        sp(c).edit().putLong("ci_end", end).putLong("ci_total", total).apply();
    }

    /** Active prompt ("Are you safe?"): type is CHECKIN, JOURNEY or DEVIATION; 0 = none. */
    public static long getPromptAt(Context c) { return sp(c).getLong("prompt_at", 0L); }
    public static String getPromptType(Context c) { return sp(c).getString("prompt_type", ""); }
    public static void setPrompt(Context c, String type, long at) {
        sp(c).edit().putString("prompt_type", type).putLong("prompt_at", at).apply();
    }
    public static final long PROMPT_GRACE_MS = 60_000L;

    // ---------------------------------------------------------------- journey
    public static boolean isJourneyActive(Context c) { return sp(c).getBoolean("j_active", false); }

    public static void startJourney(Context c, String dest, double destLat, double destLng,
                                    double startLat, double startLng, long etaTime, int shareEveryMin) {
        sp(c).edit()
                .putBoolean("j_active", true)
                .putString("j_dest", dest == null ? "" : dest)
                .putString("j_dlat", String.valueOf(destLat))
                .putString("j_dlng", String.valueOf(destLng))
                .putString("j_slat", String.valueOf(startLat))
                .putString("j_slng", String.valueOf(startLng))
                .putLong("j_start", System.currentTimeMillis())
                .putLong("j_eta", etaTime)
                .putInt("j_share", shareEveryMin)
                .putLong("j_lastshare", System.currentTimeMillis())
                .putInt("j_dev", 0)
                .putLong("j_devsnooze", 0L)
                .apply();
    }

    public static void endJourney(Context c) {
        sp(c).edit().putBoolean("j_active", false).apply();
    }

    public static String getJourneyDest(Context c) { return sp(c).getString("j_dest", ""); }
    public static double getJourneyDestLat(Context c) { return dbl(c, "j_dlat"); }
    public static double getJourneyDestLng(Context c) { return dbl(c, "j_dlng"); }
    public static double getJourneyStartLat(Context c) { return dbl(c, "j_slat"); }
    public static double getJourneyStartLng(Context c) { return dbl(c, "j_slng"); }
    public static long getJourneyStart(Context c) { return sp(c).getLong("j_start", 0L); }
    public static long getJourneyEta(Context c) { return sp(c).getLong("j_eta", 0L); }
    public static void setJourneyEta(Context c, long eta) { sp(c).edit().putLong("j_eta", eta).apply(); }
    public static int getJourneyShareMin(Context c) { return sp(c).getInt("j_share", 10); }
    public static long getJourneyLastShare(Context c) { return sp(c).getLong("j_lastshare", 0L); }
    public static void setJourneyLastShare(Context c, long t) { sp(c).edit().putLong("j_lastshare", t).apply(); }
    public static int getDeviationCount(Context c) { return sp(c).getInt("j_dev", 0); }
    public static void setDeviationCount(Context c, int n) { sp(c).edit().putInt("j_dev", n).apply(); }
    public static long getDeviationSnooze(Context c) { return sp(c).getLong("j_devsnooze", 0L); }
    public static void setDeviationSnooze(Context c, long t) { sp(c).edit().putLong("j_devsnooze", t).apply(); }
    public static boolean journeyHasDestination(Context c) {
        return !Double.isNaN(getJourneyDestLat(c)) && !Double.isNaN(getJourneyDestLng(c));
    }

    private static double dbl(Context c, String key) {
        try { return Double.parseDouble(sp(c).getString(key, "NaN")); } catch (Exception e) { return Double.NaN; }
    }

    // last known fix (written by services/activities so the dashboard can show it)
    public static void saveLastFix(Context c, double lat, double lng, float acc, long time) {
        sp(c).edit().putString("fix_lat", String.valueOf(lat)).putString("fix_lng", String.valueOf(lng))
                .putFloat("fix_acc", acc).putLong("fix_t", time).apply();
    }
    public static double getFixLat(Context c) { return dbl(c, "fix_lat"); }
    public static double getFixLng(Context c) { return dbl(c, "fix_lng"); }
    public static float getFixAcc(Context c) { return sp(c).getFloat("fix_acc", -1f); }
    public static long getFixTime(Context c) { return sp(c).getLong("fix_t", 0L); }

    // ---------------------------------------------------------------- fake call
    public static String getFakeName(Context c) { return sp(c).getString("fc_name", "Mom"); }
    public static String getFakeNumber(Context c) { return sp(c).getString("fc_number", "+91 98765 43210"); }
    public static int getFakeDelaySec(Context c) { return sp(c).getInt("fc_delay", 10); }
    public static int getFakeRingtone(Context c) { return sp(c).getInt("fc_tone", 0); }
    public static void saveFake(Context c, String name, String number, int delaySec, int tone) {
        sp(c).edit().putString("fc_name", name).putString("fc_number", number)
                .putInt("fc_delay", delaySec).putInt("fc_tone", tone).apply();
    }

    // ---------------------------------------------------------------- misc
    public static boolean isShareArrival(Context c) { return sp(c).getBoolean("share_arrival", true); }
    public static void setShareArrival(Context c, boolean v) { sp(c).edit().putBoolean("share_arrival", v).apply(); }
}
