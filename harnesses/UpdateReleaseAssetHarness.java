package studio.gba.harness;

import studio.gba.core.UpdateReleaseAsset;

public final class UpdateReleaseAssetHarness {
    private static void check(boolean result) {
        if (!result) throw new AssertionError("Studio release asset policy");
    }

    public static void main(String[] args) {
        String tag="v0.48.0", name=UpdateReleaseAsset.assetName(tag), url=UpdateReleaseAsset.apkUrl(tag);
        check(UpdateReleaseAsset.canNotify(tag, false, false, name, "uploaded", 100, url));
        check(!UpdateReleaseAsset.canNotify(tag, true, false, name, "uploaded", 100, url));
        check(!UpdateReleaseAsset.canNotify(tag, false, true, name, "uploaded", 100, url));
        check(!UpdateReleaseAsset.canNotify(tag, false, false, name, "new", 100, url));
        check(!UpdateReleaseAsset.canNotify(tag, false, false, name, "uploaded", 0, url));
        check(!UpdateReleaseAsset.canNotify(tag, false, false, name + ".sha256", "uploaded", 100, url));
        check(!UpdateReleaseAsset.canNotify(tag, false, false, name, "uploaded", 100,
            url.replace("github.com", "github.com.example.org")));
        check(!UpdateReleaseAsset.canNotify(tag, false, false, name, "uploaded", 100, url + "?ref=other"));
        check(!UpdateReleaseAsset.canNotify(tag, false, false, name, "uploaded", 100,
            url.replace("/v0.48.0/", "/v0.47.0/")));
        check(!UpdateReleaseAsset.stableTag("v0.48.0-rc.1"));
        check(!UpdateReleaseAsset.stableTag("v0.48.0/../../"));
        check(!UpdateReleaseAsset.stableTag(null));
        System.out.println("PASS Studio update eligibility: 12 release/asset/channel cases");
    }
}
