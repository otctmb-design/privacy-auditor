package com.tct.auditor.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.tct.auditor.core.AuditFinding;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Local-only storage (capability 33). Plain SQLite: scans, findings and small settings. */
public final class Db extends SQLiteOpenHelper {
    private static Db instance;

    public static synchronized Db get(Context c) {
        if (instance == null) instance = new Db(c.getApplicationContext());
        return instance;
    }

    private Db(Context c) {
        super(c, "auditor.db", null, 2);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE scans(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, label TEXT, "
            + "scope TEXT NOT NULL, simulated INTEGER NOT NULL, baseline INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE findings(id INTEGER PRIMARY KEY AUTOINCREMENT, scan_id INTEGER NOT NULL, "
            + "fkey TEXT NOT NULL, json TEXT NOT NULL)");
        db.execSQL("CREATE INDEX findings_scan ON findings(scan_id)");
        db.execSQL("CREATE TABLE settings(k TEXT PRIMARY KEY, v TEXT)");
        createSightings(db);
    }

    /** Phase 3: Tracker Radar sightings. No GPS, no place: only a time, a signal strength and a session number. */
    private static void createSightings(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sightings(id INTEGER PRIMARY KEY AUTOINCREMENT, fp TEXT NOT NULL, "
            + "kind TEXT NOT NULL, ts INTEGER NOT NULL, rssi INTEGER NOT NULL, session INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS sightings_fp ON sightings(fp)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        if (oldV < 2) createSightings(db);
    }

    /** Saves one sighting and forgets anything older than 3 days. */
    public void addSighting(String fp, String kind, long ts, int rssi, long session) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("fp", fp);
        v.put("kind", kind);
        v.put("ts", ts);
        v.put("rssi", rssi);
        v.put("session", session);
        db.insert("sightings", null, v);
        db.delete("sightings", "ts<?", new String[]{String.valueOf(ts - 3L * 24 * 3600 * 1000)});
    }

    /** Sightings of one gadget since a time, oldest first: {ts, rssi, session}. */
    public List<long[]> sightings(String fp, long since) {
        Cursor c = getReadableDatabase().query("sightings", new String[]{"ts", "rssi", "session"},
            "fp=? AND ts>=?", new String[]{fp, String.valueOf(since)}, null, null, "ts");
        List<long[]> out = new ArrayList<long[]>();
        try {
            while (c.moveToNext()) out.add(new long[]{c.getLong(0), c.getLong(1), c.getLong(2)});
        } finally {
            c.close();
        }
        return out;
    }

    public void clearSightings() {
        getWritableDatabase().delete("sightings", null, null);
    }

    public long saveScan(long time, String label, String scope, boolean simulated, List<AuditFinding> findings) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("ts", time);
            v.put("label", label);
            v.put("scope", scope);
            v.put("simulated", simulated ? 1 : 0);
            long id = db.insert("scans", null, v);
            for (AuditFinding f : findings) {
                ContentValues fv = new ContentValues();
                fv.put("scan_id", id);
                fv.put("fkey", f.key);
                fv.put("json", f.toJson().toString());
                db.insert("findings", null, fv);
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    /** Marks one scan as the trusted baseline for its scope and mode (real or demo). */
    public void setBaseline(long scanId) {
        ScanRecord r = load(scanId, false);
        if (r == null) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues off = new ContentValues();
            off.put("baseline", 0);
            db.update("scans", off, "scope=? AND simulated=?", new String[]{r.scope, r.simulated ? "1" : "0"});
            ContentValues on = new ContentValues();
            on.put("baseline", 1);
            db.update("scans", on, "id=?", new String[]{String.valueOf(scanId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public ScanRecord baselineFor(String scope, boolean simulated) {
        return first("scope=? AND simulated=? AND baseline=1", new String[]{scope, simulated ? "1" : "0"});
    }

    /** The scan saved just before this one, same scope and mode. */
    public ScanRecord previous(long scanId, String scope, boolean simulated) {
        return first("scope=? AND simulated=? AND id<?",
            new String[]{scope, simulated ? "1" : "0", String.valueOf(scanId)});
    }

    private ScanRecord first(String where, String[] args) {
        Cursor c = getReadableDatabase().query("scans", new String[]{"id"}, where, args, null, null, "id DESC", "1");
        try {
            return c.moveToFirst() ? load(c.getLong(0), true) : null;
        } finally {
            c.close();
        }
    }

    public ScanRecord load(long id, boolean withFindings) {
        Cursor c = getReadableDatabase().query("scans",
            new String[]{"id", "ts", "label", "scope", "simulated", "baseline"}, "id=?",
            new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return new ScanRecord(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getInt(4) == 1,
                c.getInt(5) == 1, withFindings ? findings(id) : null);
        } finally {
            c.close();
        }
    }

    public List<AuditFinding> findings(long scanId) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        Cursor c = getReadableDatabase().query("findings", new String[]{"json"}, "scan_id=?",
            new String[]{String.valueOf(scanId)}, null, null, "id ASC");
        try {
            while (c.moveToNext()) {
                try {
                    out.add(AuditFinding.fromJson(new JSONObject(c.getString(0))));
                } catch (Exception ignored) {
                }
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** Newest first, without findings. */
    public List<ScanRecord> list() {
        List<ScanRecord> out = new ArrayList<ScanRecord>();
        Cursor c = getReadableDatabase().query("scans",
            new String[]{"id", "ts", "label", "scope", "simulated", "baseline"}, null, null, null, null, "id DESC");
        try {
            while (c.moveToNext()) {
                out.add(new ScanRecord(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getInt(4) == 1,
                    c.getInt(5) == 1, null));
            }
        } finally {
            c.close();
        }
        return out;
    }

    public int findingCount(long scanId) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM findings WHERE scan_id=?",
            new String[]{String.valueOf(scanId)});
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public void delete(long scanId) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("findings", "scan_id=?", new String[]{String.valueOf(scanId)});
        db.delete("scans", "id=?", new String[]{String.valueOf(scanId)});
    }

    public void deleteAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("findings", null, null);
        db.delete("scans", null, null);
        db.delete("sightings", null, null);
    }

    public String setting(String key, String def) {
        Cursor c = getReadableDatabase().query("settings", new String[]{"v"}, "k=?", new String[]{key}, null, null, null);
        try {
            return c.moveToFirst() ? c.getString(0) : def;
        } finally {
            c.close();
        }
    }

    public void setSetting(String key, String value) {
        ContentValues v = new ContentValues();
        v.put("k", key);
        v.put("v", value);
        getWritableDatabase().insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void removeSetting(String key) {
        getWritableDatabase().delete("settings", "k=?", new String[]{key});
    }
}
