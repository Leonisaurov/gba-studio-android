package studio.gba.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import studio.gba.core.VersionTag;
import studio.gba.core.UpdateReleaseAsset;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Only a published release with its matching APK can trigger an update notice. */
final class UpdateChecker {
    private static final String API = "https://api.github.com/repos/Leonisaurov/gba-studio-android";
    private static final String NOTIFIED_VERSION = "lastDownloadableUpdateVersion";
    private static final String NOTIFIED_AT = "lastDownloadableUpdateTime";
    private static final long REMINDER_MS = 24L * 60 * 60 * 1000;

    private UpdateChecker() { }

    static void check(Activity activity, String installedVersion) {
        Thread worker = new Thread(() -> {
            Candidate latest = latestRelease();
            if (latest == null || !VersionTag.isNewer(latest.tag, installedVersion)) return;
            SharedPreferences store = activity.getPreferences(Activity.MODE_PRIVATE);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                long now = System.currentTimeMillis();
                long lastNotice = store.getLong(NOTIFIED_AT, 0);
                if (latest.tag.equals(store.getString(NOTIFIED_VERSION, ""))
                        && lastNotice > 0 && now >= lastNotice && now - lastNotice < REMINDER_MS) return;
                store.edit().putString(NOTIFIED_VERSION, latest.tag).putLong(NOTIFIED_AT, now).apply();
                String message = "Ya está disponible GBA Studio " + latest.tag + ".";
                if (!latest.notes.isEmpty()) message += "\n\n" + latest.notes;
                new AlertDialog.Builder(activity)
                        .setTitle("Hay una actualización disponible")
                        .setMessage(message)
                        .setNegativeButton("Ahora no", null)
                        .setNeutralButton("Ver notas", (dialog, which) -> open(activity, latest.releaseUrl))
                        .setPositiveButton("Descargar APK", (dialog, which) -> open(activity, latest.apkUrl))
                        .show();
            });
        }, "gba-update-check");
        worker.setDaemon(true);
        worker.start();
    }

    private static void open(Activity activity, String url) {
        try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, "No hay un navegador disponible para abrir GitHub.", Toast.LENGTH_LONG).show();
        }
    }

    private static Candidate latestRelease() {
        try { return selectRelease(new JSONArray(get(API + "/releases?per_page=30"))); }
        catch (Exception ignored) { return null; }
    }

    static Candidate selectRelease(JSONArray releases) {
        Candidate best = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.optJSONObject(i);
            if (release == null) continue;
            String tag = release.optString("tag_name", "");
            if (!UpdateReleaseAsset.stableTag(tag)) continue;
            JSONArray assets = release.optJSONArray("assets");
            if (assets == null) continue;
            boolean hasApk = false;
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.optJSONObject(j);
                if (asset != null && UpdateReleaseAsset.canNotify(tag, release.optBoolean("draft"),
                        release.optBoolean("prerelease"), asset.optString("name"), asset.optString("state"),
                        asset.optLong("size", 0), asset.optString("browser_download_url"))) hasApk = true;
            }
            if (!hasApk || (best != null && VersionTag.compare(tag, best.tag) <= 0)) continue;
            String notes = release.optString("body", "").trim();
            if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
            best = new Candidate(tag, notes, UpdateReleaseAsset.releaseUrl(tag), UpdateReleaseAsset.apkUrl(tag));
        }
        return best;
    }

    private static String get(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        connection.setRequestProperty("User-Agent", "GBA-Studio-Android");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IllegalStateException("GitHub API no disponible");
            try (InputStream stream = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder body = new StringBuilder();
                char[] chunk = new char[8192];
                for (int n; (n = reader.read(chunk)) != -1;) {
                    if (body.length() + n > 2_000_000) throw new IllegalStateException("Respuesta de GitHub demasiado grande");
                    body.append(chunk, 0, n);
                }
                return body.toString();
            }
        } finally {
            connection.disconnect();
        }
    }

    static final class Candidate {
        final String tag, notes, releaseUrl, apkUrl;

        Candidate(String tag, String notes, String releaseUrl, String apkUrl) {
            this.tag = tag;
            this.notes = notes;
            this.releaseUrl = releaseUrl;
            this.apkUrl = apkUrl;
        }
    }
}
