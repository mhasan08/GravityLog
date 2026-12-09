package org.diygravity.gravitylog;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CursorAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MainActivity extends Activity implements SensorEventListener {
    private static final String TAG = "GravityLog";
    private static final int REQUEST_LOCATION = 1;
    private static final int EXPORT_CSV = 2;

    private static final long SETTLE_MS = 3_000;
    private static final long SAMPLE_MS = 10_000;
    private static final long LOCATION_MS = 20_000;
    private static final long LOOKUP_MS = 6_000;

    private static final int INK = 0xff172d27;
    private static final int MUTED = 0xff485c54;
    private static final int GREEN = 0xff155549;
    private static final int SIDE_PADDING = 22;
    private static final int CORNER_RADIUS = 16;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private SensorManager sensors;
    private LocationManager locations;
    private ReadingStore store;
    private Run run;

    private Button export;
    private Button measure;
    private LinearLayout progressPanel;
    private ProgressBar progress;
    private TextView status;
    private TextView countdown;
    private HistoryAdapter historyAdapter;

    private static final class Run {
        final GravityStats stats = new GravityStats();
        final long started = SystemClock.elapsedRealtime();
        final List<CancellationSignal> requests = new ArrayList<>();

        long measuredAt;
        boolean locationDone;
        boolean positionDone;
        boolean sampleDone;
        int pendingProviders;
        Location position;
        String city;
        String country;
        String locationStatus = "Finding location…";
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        sensors = getSystemService(SensorManager.class);
        locations = getSystemService(LocationManager.class);
        store = new ReadingStore(this);
        buildScreen();
        refreshHistory();
    }

    private void buildScreen() {
        LinearLayout root = column();

        Toolbar toolbar = new Toolbar(this);
        toolbar.setTitle("Gravity Log");
        toolbar.setTitleTextColor(Color.BLACK);
        toolbar.setContentInsetsRelative(dp(SIDE_PADDING), dp(SIDE_PADDING));
        add(root, toolbar, 0);
        add(root, buildMeasureScreen(), 0);

        root.addView(buildHistory(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        TextView credit = label("Made by MH", 12, MUTED, false);
        credit.setGravity(Gravity.END);
        credit.setPaddingRelative(dp(SIDE_PADDING), dp(4), dp(SIDE_PADDING), dp(10));
        add(root, credit, 0);
        setContentView(root);
    }

    private View buildMeasureScreen() {
        LinearLayout content = column();
        content.setPadding(dp(SIDE_PADDING), dp(4), dp(SIDE_PADDING), dp(12));

        measure = new Button(this);
        measure.setText("Measure and save");
        measure.setAllCaps(false);
        measure.setTextSize(16);
        measure.setMinHeight(dp(52));
        measure.setTextColor(Color.WHITE);
        measure.setStateListAnimator(null);
        measure.setBackgroundTintList(null);

        GradientDrawable fill = surface(GREEN, CORNER_RADIUS);
        fill.setColor(new ColorStateList(
                new int[][] { new int[] { -android.R.attr.state_enabled }, new int[0] },
                new int[] { 0xff52675e, GREEN }));
        measure.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x33ffffff), fill, null));
        measure.setOnClickListener(v -> requestMeasurement());
        add(content, measure, 0);

        progressPanel = column();
        progressPanel.setVisibility(View.GONE);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax((int) SAMPLE_MS);
        progress.setProgressTintList(ColorStateList.valueOf(GREEN));
        progress.setIndeterminateTintList(ColorStateList.valueOf(GREEN));
        add(progressPanel, progress, 0);

        LinearLayout feedback = new LinearLayout(this);
        feedback.setGravity(Gravity.CENTER_VERTICAL);

        status = label("", 14, MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.addView(status, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        countdown = label("", 14, GREEN, true);
        countdown.setPaddingRelative(dp(8), 0, 0, 0);
        feedback.addView(countdown);

        add(progressPanel, feedback, 4);
        add(content, progressPanel, 10);
        return content;
    }

    private View buildHistory() {
        LinearLayout section = column();
        section.setPadding(dp(SIDE_PADDING), 0, dp(SIDE_PADDING), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView heading = label("Recent readings", 21, INK, true);
        heading.setAccessibilityHeading(true);
        header.addView(heading, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        export = textButton("Export CSV");
        export.setOnClickListener(v -> chooseExport());
        header.addView(export, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        add(section, header, 0);

        FrameLayout results = new FrameLayout(this);
        section.addView(results, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        ListView list = new ListView(this);
        list.setDivider(null);
        results.addView(list);

        TextView empty = label("No saved readings yet.", 16, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        results.addView(empty);

        historyAdapter = new HistoryAdapter(null);
        list.setAdapter(historyAdapter);
        list.setEmptyView(empty);

        return section;
    }

    private void refreshHistory() {
        Cursor rows = store.newestFirst();
        historyAdapter.changeCursor(rows);
        export.setEnabled(rows.getCount() > 0);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button textButton(String title) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(new ColorStateList(
                new int[][] { new int[] { -android.R.attr.state_enabled }, new int[0] },
                new int[] { MUTED, GREEN }));
        button.setMinHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        return button;
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void add(LinearLayout parent, View child, int marginTop) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(marginTop);
        parent.addView(child, params);
    }

    private boolean hasPermission(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMeasurement() {
        if (hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                || hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            startMeasurement();
        } else {
            requestPermissions(new String[] {
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            }, REQUEST_LOCATION);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == REQUEST_LOCATION && grants.length > 0) startMeasurement();
    }

    private void startMeasurement() {
        if (run != null) return;

        Sensor accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (accelerometer == null || !sensors.registerListener(
                this, accelerometer, SensorManager.SENSOR_DELAY_GAME)) {
            notifyUser("The accelerometer is unavailable.");
            return;
        }

        Run current = new Run();
        run = current;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        measure.setEnabled(false);
        progressPanel.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true);
        countdown.setVisibility(View.GONE);
        status.setText("Set the phone down. Sampling starts in 3 seconds.");

        handler.postDelayed(() -> updateSamplingProgress(current), SETTLE_MS);
        handler.postDelayed(() -> completeSample(current), SETTLE_MS + SAMPLE_MS);
        startLocation(current);
    }

    private void updateSamplingProgress(Run current) {
        if (run != current || current.sampleDone) return;

        if (progress.isIndeterminate()) {
            progress.setIndeterminate(false);
            progress.setProgress(0);
            status.setText("Keep the phone still");
            countdown.setVisibility(View.VISIBLE);
        }

        long elapsed = SystemClock.elapsedRealtime() - current.started - SETTLE_MS;
        long sampled = Math.max(0, Math.min(elapsed, SAMPLE_MS));
        progress.setProgress((int) sampled, true);

        long secondsLeft = (SAMPLE_MS - sampled + 999) / 1000;
        String remaining = String.format(Locale.getDefault(), "%d s left", secondsLeft);
        if (!remaining.contentEquals(countdown.getText())) countdown.setText(remaining);

        if (sampled < SAMPLE_MS) {
            handler.postDelayed(() -> updateSamplingProgress(current), 200);
        }
    }

    @Override public void onSensorChanged(SensorEvent event) {
        Run current = run;
        if (current == null || current.sampleDone) return;

        long elapsed = event.timestamp / 1_000_000L - current.started;
        if (elapsed < SETTLE_MS || elapsed >= SETTLE_MS + SAMPLE_MS) return;

        if (current.stats.count == 0) {
            current.measuredAt = System.currentTimeMillis()
                    - (SystemClock.elapsedRealtime() - event.timestamp / 1_000_000L);
        }
        current.stats.add(event.values[0], event.values[1], event.values[2]);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void completeSample(Run current) {
        if (run != current) return;

        sensors.unregisterListener(this);
        if (current.stats.count < 20) {
            endRun();
            notifyUser("Too few accelerometer samples. Try again with the app open.");
            return;
        }

        current.sampleDone = true;
        countdown.setVisibility(View.GONE);
        saveIfReady(current);
    }

    private void startLocation(Run current) {
        boolean precise = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean approximate = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION);

        if (!precise && !approximate) {
            finishLocation(current, "Location permission unavailable.");
            return;
        }
        if (!locations.isLocationEnabled()) {
            finishLocation(current, "Location is switched off.");
            return;
        }

        List<String> providers = new ArrayList<>();
        if (precise) providers.add(LocationManager.GPS_PROVIDER);
        providers.add(LocationManager.FUSED_PROVIDER);
        providers.add(LocationManager.NETWORK_PROVIDER);

        for (String provider : providers) {
            if (!locations.hasProvider(provider) || !locations.isProviderEnabled(provider)) {
                continue;
            }

            CancellationSignal request = new CancellationSignal();
            try {
                locations.getCurrentLocation(provider, request, getMainExecutor(),
                        fix -> receiveFix(current, fix));
                current.requests.add(request);
                current.pendingProviders++;
            } catch (IllegalArgumentException | SecurityException error) {
                Log.w(TAG, "Location provider unavailable", error);
            }
        }

        if (current.pendingProviders == 0) {
            completePosition(current);
        } else {
            handler.postDelayed(() -> completePosition(current), LOCATION_MS);
        }
    }

    private void receiveFix(Run current, Location fix) {
        if (run != current || current.positionDone) return;

        current.pendingProviders--;
        if (fix != null && fix.getElapsedRealtimeNanos() / 1_000_000L >= current.started - 5_000) {
            if (LocationManager.GPS_PROVIDER.equals(fix.getProvider())) {
                current.position = fix;
                completePosition(current);
                return;
            }

            if (current.position == null || (fix.hasAccuracy()
                    && (!current.position.hasAccuracy()
                    || fix.getAccuracy() < current.position.getAccuracy()))) {
                current.position = fix;
            }
        }

        if (current.pendingProviders == 0) completePosition(current);
    }

    private void completePosition(Run current) {
        if (run != current || current.positionDone || current.locationDone) return;

        current.positionDone = true;
        cancelLocationRequests(current);
        Location fix = current.position;
        if (fix == null) {
            finishLocation(current, "No recent location fix.");
            return;
        }

        current.locationStatus = "Looking up city and country…";
        if (current.sampleDone) status.setText(current.locationStatus);

        if (!Geocoder.isPresent()) {
            finishLocation(current, "City and country lookup unavailable.");
            return;
        }

        try {
            Geocoder geocoder = new Geocoder(this, Locale.getDefault());
            geocoder.getFromLocation(fix.getLatitude(), fix.getLongitude(), 1,
                    new Geocoder.GeocodeListener() {
                        @Override public void onGeocode(List<Address> addresses) {
                            handler.post(() -> applyPlace(current, addresses));
                        }

                        @Override public void onError(String message) {
                            handler.post(() -> finishLocation(current,
                                    "City and country lookup unavailable."));
                        }
                    });

            handler.postDelayed(() -> finishLocation(
                    current, "City and country lookup timed out."), LOOKUP_MS);
        } catch (IllegalArgumentException | IllegalStateException error) {
            finishLocation(current, "City and country lookup unavailable.");
        }
    }

    private void applyPlace(Run current, List<Address> addresses) {
        if (run != current || current.locationDone) return;

        if (!addresses.isEmpty()) {
            Address address = addresses.get(0);
            current.city = address.getLocality();
            current.country = address.getCountryName();
        }

        String placeStatus = current.city == null && current.country == null
                ? "City and country unavailable."
                : current.city == null ? "City unavailable."
                : current.country == null ? "Country unavailable." : "";

        finishLocation(current, placeStatus);
    }

    private void finishLocation(Run current, String message) {
        if (run != current || current.locationDone) return;
        current.locationDone = true;
        current.locationStatus = message;
        saveIfReady(current);
    }

    private void saveIfReady(Run current) {
        if (!current.sampleDone) return;

        if (!current.locationDone) {
            progress.setIndeterminate(true);
            status.setText(current.locationStatus);
            return;
        }

        try {
            store.save(current.measuredAt, current.stats, current.position, current.city, current.country);
        } catch (SQLiteException error) {
            Log.e(TAG, "Could not save reading", error);
            endRun();
            notifyUser("Could not save this reading.");
            return;
        }

        endRun();
        refreshHistory();

        String message = String.format(Locale.getDefault(), "Saved %.3f m/s²", current.stats.mean);
        if (!current.locationStatus.isEmpty()) message += "\n" + current.locationStatus;
        notifyUser(message);
    }

    private void cancelLocationRequests(Run current) {
        for (CancellationSignal request : current.requests) request.cancel();
        current.requests.clear();
    }

    private void endRun() {
        Run current = run;
        run = null;
        if (current != null) cancelLocationRequests(current);
        handler.removeCallbacksAndMessages(null);
        sensors.unregisterListener(this);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        measure.setEnabled(true);
        progressPanel.setVisibility(View.GONE);
    }

    @Override protected void onStop() {
        if (run != null) {
            endRun();
            notifyUser("Measurement interrupted. Tap Measure and save to try again.");
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        historyAdapter.changeCursor(null);
        store.close();
        super.onDestroy();
    }

    private void notifyUser(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private final class HistoryAdapter extends CursorAdapter {
        private final DateFormat dateFormat =
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        private final Set<Long> expanded = new HashSet<>();

        HistoryAdapter(Cursor rows) {
            super(MainActivity.this, rows, 0);
        }

        @Override public View newView(Context context, Cursor rows, ViewGroup parent) {
            LinearLayout container = column();
            container.setPadding(0, dp(4), 0, dp(4));

            LinearLayout card = column();
            card.setBackground(surface(Color.WHITE, CORNER_RADIUS));
            card.setPadding(dp(16), dp(10), dp(12), dp(6));

            LinearLayout top = new LinearLayout(context);
            top.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout value = new LinearLayout(context);
            value.setBaselineAligned(true);
            TextView magnitude = label("", 30, INK, true);
            value.addView(magnitude);

            TextView unit = label("m/s²", 15, MUTED, false);
            unit.setPaddingRelative(dp(6), 0, 0, 0);
            value.addView(unit);
            top.addView(value, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            ImageButton delete = new ImageButton(context, null, android.R.attr.borderlessButtonStyle);
            delete.setImageResource(R.drawable.ic_delete);
            delete.setImageTintList(ColorStateList.valueOf(MUTED));
            delete.setScaleType(ImageView.ScaleType.FIT_CENTER);
            delete.setPadding(dp(12), dp(12), dp(12), dp(12));
            top.addView(delete, new LinearLayout.LayoutParams(dp(48), dp(48)));
            add(card, top, 0);

            TextView place = label("", 16, INK, true);
            add(card, place, 2);

            TextView date = label("", 14, MUTED, false);
            add(card, date, 3);

            Button detailsButton = textButton("Details");
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            buttonParams.gravity = Gravity.START;
            card.addView(detailsButton, buttonParams);

            TextView details = label("", 14, MUTED, false);
            details.setPadding(0, 0, 0, dp(8));
            add(card, details, 0);

            add(container, card, 0);
            container.setTag(new HistoryViews(magnitude, place, date, details, detailsButton, delete));
            return container;
        }

        @Override public void bindView(View view, Context context, Cursor rows) {
            HistoryViews labels = (HistoryViews) view.getTag();
            long id = rows.getLong(rows.getColumnIndexOrThrow("_id"));

            labels.magnitude.setText(String.format(Locale.getDefault(), "%.3f", rows.getDouble(1)));
            labels.place.setText(placeLabel(rows));

            String time = dateFormat.format(new Date(rows.getLong(0)));
            labels.date.setText(time);

            String sampling = String.format(Locale.getDefault(), "SD %.3f m/s² · %d samples",
                    rows.getDouble(2), rows.getInt(3));
            labels.details.setText(locationDetails(rows) + "\n" + sampling);

            showDetails(labels, expanded.contains(id));
            labels.detailsButton.setOnClickListener(v -> {
                boolean show = expanded.add(id);
                if (!show) expanded.remove(id);
                showDetails(labels, show);
            });

            labels.delete.setContentDescription("Delete reading from " + time);
            labels.delete.setOnClickListener(v -> confirmDelete(id));
        }

        private void showDetails(HistoryViews labels, boolean visible) {
            labels.details.setVisibility(visible ? View.VISIBLE : View.GONE);
            labels.detailsButton.setText(visible ? "Hide details" : "Details");
        }
    }

    private static final class HistoryViews {
        final TextView magnitude;
        final TextView place;
        final TextView date;
        final TextView details;
        final Button detailsButton;
        final ImageButton delete;

        HistoryViews(TextView magnitude, TextView place, TextView date, TextView details,
                     Button detailsButton, ImageButton delete) {
            this.magnitude = magnitude;
            this.place = place;
            this.date = date;
            this.details = details;
            this.detailsButton = detailsButton;
            this.delete = delete;
        }
    }

    private void confirmDelete(long id) {
        new AlertDialog.Builder(this)
                .setTitle("Delete this reading?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    try {
                        store.deleteReading(id);
                    } catch (SQLiteException error) {
                        Log.e(TAG, "Could not delete reading", error);
                        notifyUser("Could not delete this reading.");
                        return;
                    }

                    historyAdapter.expanded.remove(id);
                    refreshHistory();
                })
                .show();
    }

    private String placeLabel(Cursor rows) {
        List<String> place = new ArrayList<>();
        if (!rows.isNull(9)) place.add(rows.getString(9));
        if (!rows.isNull(10)) place.add(rows.getString(10));

        if (!place.isEmpty()) return String.join(", ", place);
        return rows.isNull(4) ? "Location unavailable" : "Place name unavailable";
    }

    private String locationDetails(Cursor rows) {
        if (rows.isNull(4) || rows.isNull(5)) return "Coordinates unavailable";

        String provider = LocationManager.GPS_PROVIDER.equals(rows.getString(7))
                ? "GPS" : rows.getString(7);
        String coordinates = String.format(
                Locale.US, "%.5f°, %.5f°", rows.getDouble(4), rows.getDouble(5));
        String accuracy = rows.isNull(6) ? "" : String.format(
                Locale.getDefault(), " · %.0f m accuracy", rows.getDouble(6));
        String source = provider == null ? "" : " · " + provider;

        return coordinates + source + accuracy;
    }

    private void chooseExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, "gravity-readings.csv");
        startActivityForResult(intent, EXPORT_CSV);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != EXPORT_CSV || resultCode != RESULT_OK || data == null) return;

        Uri destination = data.getData();
        if (destination == null) return;
        new Thread(() -> writeExport(destination), "gravity-csv-export").start();
    }

    private void writeExport(Uri destination) {
        String message;
        try (ReadingStore exportStore = new ReadingStore(getApplicationContext());
             OutputStream stream = getContentResolver().openOutputStream(destination, "wt")) {
            if (stream == null) throw new IOException("Destination unavailable");

            try (OutputStreamWriter writer = new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
                exportStore.exportCsv(writer);
            }
            message = "CSV exported.";
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Could not export readings", error);
            message = "Could not export the CSV.";
        }

        String outcome = message;
        runOnUiThread(() -> Toast.makeText(this, outcome, Toast.LENGTH_SHORT).show());
    }
}