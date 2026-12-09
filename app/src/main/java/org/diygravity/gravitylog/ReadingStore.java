package org.diygravity.gravitylog;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.util.Arrays;

final class ReadingStore extends SQLiteOpenHelper {
    private static final String[] COLUMNS = {
        "measured_at_ms", "g_m_s2", "sample_sd_m_s2", "samples", "latitude_deg",
        "longitude_deg", "accuracy_m", "location_provider", "fix_at_ms", "city", "country"
    };

    ReadingStore(Context context) {
        super(context, "readings.db", null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE readings (id INTEGER PRIMARY KEY, measured_at_ms INTEGER NOT NULL,"
                + "g_m_s2 REAL NOT NULL, sample_sd_m_s2 REAL NOT NULL, samples INTEGER NOT NULL,"
                + "latitude_deg REAL, longitude_deg REAL, accuracy_m REAL,"
                + "location_provider TEXT, fix_at_ms INTEGER, city TEXT, country TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported database upgrade");
    }

    void save(long measuredAt, GravityStats stats, Location location, String city, String country) {
        ContentValues row = new ContentValues();
        row.put("measured_at_ms", measuredAt);
        row.put("g_m_s2", stats.mean);
        row.put("sample_sd_m_s2", stats.sampleSd());
        row.put("samples", stats.count);
        if (location != null) {
            row.put("latitude_deg", location.getLatitude());
            row.put("longitude_deg", location.getLongitude());
            if (location.hasAccuracy()) row.put("accuracy_m", location.getAccuracy());
            row.put("location_provider", location.getProvider());
            row.put("fix_at_ms", location.getTime());
        }
        row.put("city", city);
        row.put("country", country);
        getWritableDatabase().insertOrThrow("readings", null, row);
    }

    void deleteReading(long id) {
        getWritableDatabase().delete(
                "readings", "id = ?", new String[] {Long.toString(id)});
    }

    Cursor newestFirst() {
        String[] historyColumns = Arrays.copyOf(COLUMNS, COLUMNS.length + 1);
        historyColumns[COLUMNS.length] = "id AS _id";
        return getReadableDatabase().query(
                "readings", historyColumns, null, null, null, null, "id DESC");
    }

    void exportCsv(Writer writer) throws IOException {
        writer.write("measured_at_utc,g_m_s2,sample_sd_m_s2,samples,latitude_deg,"
                + "longitude_deg,accuracy_m,location_provider,fix_at_utc,city,country\r\n");
        try (Cursor rows = getReadableDatabase().query(
                "readings", COLUMNS, null, null, null, null, "id ASC")) {
            while (rows.moveToNext()) {
                for (int i = 0; i < COLUMNS.length; i++) {
                    if (i > 0) writer.write(',');
                    if (rows.isNull(i)) continue;
                    String value = (i == 0 || i == 8)
                            ? Instant.ofEpochMilli(rows.getLong(i)).toString() : rows.getString(i);
                    writer.write('"');
                    writer.write(value.replace("\"", "\"\""));
                    writer.write('"');
                }
                writer.write("\r\n");
            }
        }
    }
}
