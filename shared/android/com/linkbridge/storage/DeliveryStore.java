package com.linkbridge.storage;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A write-ahead journal; completing an item and deleting pending state is one commit. */
public final class DeliveryStore {
    private final SharedPreferences preferences;

    public DeliveryStore(Context context) {
        preferences = context.getSharedPreferences("linkbridge_receipts", Context.MODE_PRIVATE);
    }

    private JSONObject pending() throws JSONException {
        return new JSONObject(preferences.getString("pending_deliveries", "{}"));
    }

    private JSONArray receipts() throws JSONException {
        return new JSONArray(preferences.getString("saved_item_ids", "[]"));
    }

    public synchronized String read(String id) throws JSONException {
        JSONArray saved = receipts();
        for (int i = 0; i < saved.length(); i++) {
            if (id.equals(saved.getString(i))) return new JSONObject().put("phase", "saved").put("id", id).toString();
        }
        JSONObject entry = pending().optJSONObject(id);
        return entry == null ? null : entry.toString();
    }

    public synchronized boolean begin(String encoded) throws JSONException {
        JSONObject entry = new JSONObject(encoded);
        String id = entry.getString("id");
        if (id.isEmpty() || id.length() > 128 || !"pending".equals(entry.getString("phase")) ||
            entry.getString("filePath").isEmpty() || entry.getString("url").isEmpty() ||
            entry.getInt("page") < 0) throw new JSONException("Invalid recovery journal");
        entry.getJSONArray("linkIds");
        // Replacing a baseline could conceal an already inserted link.
        if (read(id) != null) throw new JSONException("Delivery already has a journal");
        JSONObject entries = pending();
        entries.put(id, entry);
        return preferences.edit().putString("pending_deliveries", entries.toString()).commit();
    }

    /** Forgets an unfinished delivery, so that its link may go to any page. Never touches a receipt. */
    public synchronized boolean abandon(String id) throws JSONException {
        JSONObject entries = pending();
        return entries.remove(id) == null ||
            preferences.edit().putString("pending_deliveries", entries.toString()).commit();
    }

    public synchronized boolean complete(String id) throws JSONException {
        JSONObject entries = pending();
        String existing = read(id);
        if (existing == null) throw new JSONException("Missing recovery journal");
        if ("saved".equals(new JSONObject(existing).getString("phase"))) return true;
        JSONArray saved = receipts();
        saved.put(id);
        entries.remove(id);
        // No receipt eviction: an old queued retry must remain idempotent.
        return preferences.edit().putString("saved_item_ids", saved.toString())
            .putString("pending_deliveries", entries.toString()).commit();
    }
}
