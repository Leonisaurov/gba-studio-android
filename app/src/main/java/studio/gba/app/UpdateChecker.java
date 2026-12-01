package studio.gba.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import studio.gba.core.VersionTag;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Busca tags y releases públicos sin bloquear el hilo de la interfaz. */
final class UpdateChecker {
    private static final String API = "https://api.github.com/repos/Leonisaurov/gba-studio-android";
    private static final String RELEASES_PAGE = "https://github.com/Leonisaurov/gba-studio-android/releases";
    private static final String NOTIFIED_VERSION = "lastNotifiedUpdateVersion";

    private UpdateChecker() { }

    static void check(Activity activity, String installedVersion) {
        Thread worker = new Thread(() -> {
            Candidate latest = latestPublishedVersion();
            if (latest == null || !VersionTag.isNewer(latest.tag, installedVersion)) return;
            String previousNotice = activity.getPreferences(Activity.MODE_PRIVATE).getString(NOTIFIED_VERSION, "");
            if (latest.tag.equals(previousNotice)) return;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                activity.getPreferences(Activity.MODE_PRIVATE).edit().putString(NOTIFIED_VERSION, latest.tag).apply();
                String message = "Encontré GBA Studio " + latest.tag + ".";
                if (!latest.notes.isEmpty()) message += "\n\n" + latest.notes;
                new AlertDialog.Builder(activity)
                        .setTitle("Hay una actualización disponible")
                        .setMessage(message)
                        .setNegativeButton("Ahora no", null)
                        .setPositiveButton("Ver actualización", (dialog, which) -> {
                            Intent openRelease = new Intent(Intent.ACTION_VIEW, Uri.parse(latest.url));
                            activity.startActivity(openRelease);
                        })
                        .show();
            });
        }, "gba-update-check");
        worker.setDaemon(true);
        worker.start();
    }

    private static Candidate latestPublishedVersion() {
        Candidate best = latestRelease();
        Candidate tag = latestTag();
        if (isBetter(tag, best)) best = tag;
        return best;
    }

    private static Candidate latestRelease() {
        try {
            JSONArray releases = new JSONArray(get(API + "/releases?per_page=30"));
            Candidate best = null;
            for (int i = 0; i < releases.length(); i++) {
                JSONObject release = releases.optJSONObject(i);
                if (release == null || release.optBoolean("draft") || release.optBoolean("prerelease")) continue;
                String tag = release.optString("tag_name", "");
                if (!isVersion(tag)) continue;
                String url = release.optString("html_url", "");
                if (url.isEmpty()) url = releaseUrl(tag);
                Candidate candidate = new Candidate(tag, release.optString("body", "").trim(), url, true);
                if (isBetter(candidate, best)) best = candidate;
            }
            return best;
        } catch (Exception ignored) { return null; }
    }

    private static Candidate latestTag() {
        try {
            JSONArray tags = new JSONArray(get(API + "/tags?per_page=100"));
            Candidate best = null;
            for (int i = 0; i < tags.length(); i++) {
                JSONObject item = tags.optJSONObject(i);
                String tag = item == null ? "" : item.optString("name", "");
                if (!isVersion(tag)) continue;
                Candidate candidate = new Candidate(tag, "", releaseUrl(tag), false);
                if (isBetter(candidate, best)) best = candidate;
            }
            return best;
        } catch (Exception ignored) { return null; }
    }

    private static boolean isBetter(Candidate candidate, Candidate current) {
        if (candidate == null) return false;
        if (current == null) return true;
        int order = VersionTag.compare(candidate.tag, current.tag);
        return order > 0 || (order == 0 && candidate.isRelease && !current.isRelease);
    }

    private static boolean isVersion(String value) {
        try { VersionTag.compare(value, value); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    private static String releaseUrl(String tag) {
        return RELEASES_PAGE + "/tag/" + Uri.encode(tag);
    }

    private static String get(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        connection.setRequestProperty("User-Agent", "GBA-Studio-Android");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IllegalStateException("GitHub API no disponible");
            try (InputStream stream = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder body = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
                return body.toString();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static final class Candidate {
        final String tag;
        final String notes;
        final String url;
        final boolean isRelease;

        Candidate(String tag, String notes, String url, boolean isRelease) {
            this.tag = tag;
            this.notes = notes;
            this.url = url;
            this.isRelease = isRelease;
        }
    }
}
