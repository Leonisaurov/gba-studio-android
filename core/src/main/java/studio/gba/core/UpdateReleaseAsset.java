package studio.gba.core;

/** Stable update channel and the exact APK path emitted by Studio CI. */
public final class UpdateReleaseAsset {
    private static final String RELEASES = "https://github.com/Leonisaurov/gba-studio-android/releases";

    private UpdateReleaseAsset() { }

    public static boolean stableTag(String tag) {
        return tag != null && tag.matches("v[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}");
    }

    public static String releaseUrl(String tag) { return RELEASES + "/tag/" + tag; }

    public static String assetName(String tag) { return "GBA-Studio-" + tag + ".apk"; }

    public static String apkUrl(String tag) { return RELEASES + "/download/" + tag + "/" + assetName(tag); }

    public static boolean canNotify(String tag, boolean draft, boolean prerelease,
                                    String name, String state, long size, String url) {
        return stableTag(tag) && !draft && !prerelease && size > 0
                && assetName(tag).equals(name) && "uploaded".equals(state) && apkUrl(tag).equals(url);
    }
}
