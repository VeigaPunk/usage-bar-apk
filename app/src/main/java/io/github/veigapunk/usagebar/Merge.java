package io.github.veigapunk.usagebar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Joins what the phone measured itself with what a paired PC, if any, last measured. */
final class Merge {
    /** Same cut-off as the bar. */
    static final long STALE_MS = 20 * 60_000L;

    static final class Entry {
        final String id;
        final JSONObject rec;
        final long at;
        final boolean fromPc;

        Entry(String id, JSONObject rec, long at, boolean fromPc) {
            this.id = id;
            this.rec = rec;
            this.at = at;
            this.fromPc = fromPc;
        }

        boolean stale(long now) {
            return now - at > STALE_MS;
        }
    }

    private Merge() {}

    /**
     * The PC sees more (every account, spend per model), so its record wins
     * while it is fresh; otherwise the newer of the two does. A provider with
     * nothing to show is left out, unless the user gave this phone a key for it.
     */
    static List<Entry> entries(JSONObject pc, JSONObject direct) {
        return entries(pc, direct, System.currentTimeMillis());
    }

    static List<Entry> entries(JSONObject pc, JSONObject direct, long now) {
        JSONObject providers = pc.optJSONObject("providers");
        Long stamp = Fmt.millis(Rec.str(pc, "updated_at"));
        long pcAt = stamp == null ? 0 : stamp;
        List<Entry> out = new ArrayList<>();
        for (String id : order(pc.optJSONArray("roster"))) {
            JSONObject theirs = providers == null ? null : providers.optJSONObject(id);
            JSONObject slot = direct.optJSONObject(id);
            JSONObject mine = slot == null ? null : slot.optJSONObject("rec");
            long mineAt = slot == null ? 0 : slot.optLong("at");
            boolean pcOk = Rec.usable(theirs), mineOk = Rec.usable(mine);
            if (pcOk && (!mineOk || now - pcAt <= STALE_MS || pcAt >= mineAt)) out.add(new Entry(id, theirs, pcAt, true));
            else if (mine != null) out.add(new Entry(id, mine, mineAt, false));
        }
        return out;
    }

    private static List<String> order(JSONArray roster) {
        List<String> out = new ArrayList<>();
        for (int i = 0; roster != null && i < roster.length(); i++) {
            String id = roster.optString(i);
            if (Rec.index(id) >= 0 && !out.contains(id)) out.add(id);
        }
        for (String id : Rec.IDS) if (!out.contains(id)) out.add(id);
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
