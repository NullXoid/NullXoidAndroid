package com.nullxoid.android.models;

import com.nullxoid.android.models.shared.ModelCatalog;

/** A one-read offer, scoped to this boot and the exact catalog revision. No file paths in the ledger. */
final class Delivery {
    static final long TTL_MS = 10 * 60 * 1000L;
    final String recipient;
    final ModelCatalog.Artifact model;
    final int boot;
    final long issued;
    Delivery(String recipient, ModelCatalog.Artifact model, int boot, long issued) {
        this.recipient = recipient; this.model = model; this.boot = boot; this.issued = issued;
    }
    boolean active(int currentBoot, long now) {
        return boot >= 0 && currentBoot == boot && issued >= 0 && now >= issued && now - issued < TTL_MS;
    }
    String encode() {
        return recipient + "|" + model.id + "|" + model.revision + "|" + model.sha256 + "|" + boot + "|" + issued;
    }
    static Delivery decode(Object value) {
        if (!(value instanceof String)) return null;
        String[] fields = ((String) value).split("\\|", -1);
        if (fields.length != 6) return null;
        ModelCatalog.Artifact a = ModelCatalog.byId(fields[1]);
        if (a == null || !a.revision.equals(fields[2]) || !a.sha256.equals(fields[3])) return null;
        try { return new Delivery(fields[0], a, Integer.parseInt(fields[4]), Long.parseLong(fields[5])); }
        catch (NumberFormatException invalid) { return null; }
    }
}
