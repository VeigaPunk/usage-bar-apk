package io.github.veigapunk.usagebar;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The saved readings, one per provider. */
final class Merge {
    /** Same cut-off as the bar. */
    static final long STALE_MS = 20 * 60_000L;

    static final class Entry {
        final String id;
        final JSONObject rec;
        final long at;

        Entry(String id, JSONObject rec, long at) {
            this.id = id;
            this.rec = rec;
            this.at = at;
        }

        boolean stale(long now) {
            return now - at > STALE_MS;
        }
    }

    private Merge() {}

    /** What each connected provider last reported, in the bar's order. */
    static List<Entry> entries(JSONObject direct) {
        List<Entry> out = new ArrayList<>();
        for (String id : Rec.IDS) {
            JSONObject slot = direct.optJSONObject(id);
            JSONObject rec = slot == null ? null : slot.optJSONObject("rec");
            if (rec != null) out.add(new Entry(id, rec, slot.optLong("at")));
        }
        return out;
    }

    /** A failed probe keeps the last good reading, with its own age, and notes why. */
    static JSONObject keepLastGood(JSONObject old, JSONObject rec, long now) throws JSONException {
        JSONObject was = old == null ? null : old.optJSONObject("rec");
        if (!"ok".equals(Rec.str(rec, "status")) && was != null && "ok".equals(Rec.str(was, "status"))) {
            return new JSONObject(old.toString())
                .put("rec", new JSONObject(was.toString()).put("last_error", Rec.str(rec, "reason")));
        }
        return new JSONObject().put("rec", rec).put("at", now);
    }

    static Entry find(List<Entry> all, String id) {
        for (Entry e : all) if (e.id.equals(id)) return e;
        return null;
    }

    static String next(List<Entry> all, String id) {
        if (all.isEmpty()) return id;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(id)) return all.get((i + 1) % all.size()).id;
        return all.get(0).id;
    }
}
