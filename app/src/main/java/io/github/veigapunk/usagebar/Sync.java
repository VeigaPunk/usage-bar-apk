package io.github.veigapunk.usagebar;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** One refresh of every source. Blocking: call it off the main thread. */
final class Sync {
    static final Object LOCK = new Object();
    private static final Object RUN = new Object();

    private Sync() {}

    static void run(Context context) {
        synchronized (RUN) {
            Store store = new Store(context);
            PcLink link = store.pc();
            ExecutorService pool = Executors.newFixedThreadPool(7);
            try {
                Future<JSONObject> pc = link == null ? null : pool.submit(link::fetch);
                Map<String, List<String>> asked = new LinkedHashMap<>();
                Map<String, Future<JSONObject>> direct = new LinkedHashMap<>();
                String install = store.installId();
                for (String id : Direct.IDS) {
                    List<String> keys = store.keys(id);
                    if (keys.isEmpty()) continue;
                    asked.put(id, keys);
                    direct.put(id, pool.submit(() -> Direct.probe(id, keys, Http.DIRECT, install, System.currentTimeMillis())));
                }
                if (pc != null) savePc(store, link, pc);
                for (Map.Entry<String, Future<JSONObject>> e : direct.entrySet()) {
                    JSONObject rec = e.getValue().get();
                    synchronized (LOCK) {
                        // The keys may have changed while the request was out.
                        if (!store.keys(e.getKey()).equals(asked.get(e.getKey()))) continue;
                        JSONObject all = store.read("direct.json");
                        all.put(e.getKey(), Merge.keepLastGood(all.optJSONObject(e.getKey()), rec, System.currentTimeMillis()));
                        store.write("direct.json", all);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | JSONException e) {
                // Readings already saved stay; the next refresh tries again.
            } finally {
                pool.shutdownNow();
            }
            BarWidget.updateAll(context);
        }
    }

    private static void savePc(Store store, PcLink link, Future<JSONObject> pc) throws InterruptedException, JSONException {
        JSONObject body;
        try {
            body = pc.get();
        } catch (ExecutionException e) {
            String code = e.getCause() instanceof Http.Fail ? ((Http.Fail) e.getCause()).code : "bad_payload";
            body = store.read("pc.json").put("error", code);
        }
        PcLink current = store.pc();
        if (current != null && current.toJson().equals(link.toJson())) store.write("pc.json", body);
    }

    static List<Merge.Entry> entries(Store store) {
        return new ArrayList<>(Merge.entries(store.read("pc.json"), store.read("direct.json")));
    }
}
