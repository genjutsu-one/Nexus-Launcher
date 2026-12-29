package com.threethan.launcher.updater;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import androidx.annotation.NonNull;

import com.threethan.launcher.BuildConfig;
import com.threethan.launchercore.lib.FileLib;
import com.threethan.launcher.R;
import com.threethan.launchercore.util.CustomDialog;

import org.json.JSONObject;

import java.util.function.Consumer;

/**
 * General Purpose App Updater which check for and pulls updates from GitHub
 * @noinspection unused
 */
public abstract class AppUpdater extends RemotePackageUpdater {
    public static final String URL_GITHUB_RELEASE_TEMPLATE =
            "https://github.com/%s/releases/download/%s/%s.apk";

    private static final String URL_GITHUB_API_TEMPLATE =
            "https://api.github.com/repos/%s/releases/latest";

    private static boolean updateAvailable = false;

    /**
     * Gets the package name of the app
     * @return Package name of the main app
     */
    protected String getAppPackageName() {
        return activity.getPackageName();
    }

    /**
     * Gets the display name of the app (used for popups)
     * @return Display name of the main app
     */
    protected abstract String getAppDisplayName();

    /**
     * Gets the download name of the app. Also used as a display name.
     * @return Name of the apk to download from the latest release, excluding .apk extension
     */
    protected abstract String getAppDownloadName();
    private volatile String releaseAsset;
    private RemotePackage getAppPackage(String releaseTag) {
        return new RemotePackage(getAppPackageName(), releaseTag,
                releaseAsset != null ? releaseAsset : String.format(URL_GITHUB_RELEASE_TEMPLATE,
                        getGitRepo(), releaseTag, getAppDownloadName())) {
            @NonNull
            @Override
            public String toString() {
                return getAppDisplayName();
            }
        };
    }

    /**
     * Gets the github repo of the app
     * @return GitHub repo in the format my-acct/my-app-repo
     */
    protected abstract String getGitRepo();

    public AppUpdater(Activity activity) {
        super(activity);
    }

    private static boolean hasUpdateDialog = false;
    /**
     * Shows a dialog prompting the user to download & install a main app update
     * @param currentVersion Current launcher version name
     * @param newVersion New launcher version name
     */
    protected void showAppUpdateDialog(String currentVersion, String newVersion) {
        if (hasUpdateDialog) return;
        try {
            new CustomDialog.Builder(activity)
                .setTitle(R.string.update_title)
                .setMessage(activity.getString(R.string.update_content, currentVersion, newVersion))
                .setPositiveButton(R.string.update_button, (dialog, which) ->
                        downloadPackage(getAppPackage(newVersion)))
                .setNegativeButton(R.string.update_skip_button, (dialog, which) -> {
                    dialog.dismiss();
                    skipAppUpdate(newVersion);
                })
                .setOnDismissListener(d -> hasUpdateDialog = false)
                .show();
            hasUpdateDialog = true;
        } catch (Exception ignored) {} // This is not critical, and may fail if the launcher window isn't visible
    }

    /**
     * Checks if an update to the main app has previously been identified by checking the DataStore.
     * Shows updates even if skipped.
     * @return True if an update is available
     */
    public static boolean isAppUpdateAvailable() {
        return updateAvailable;
    }

    /**
     * Checks for a main app update, and prompts the user if one is found
     */
    public void checkAppUpdateInteractive() {
        checkAppLatestVersion(this::promptIfNewer);
    }

    /**
     * Checks for a main app update, and installs it
     */
    public void checkAppUpdateAndInstall() {
        checkAppLatestVersion(this::updateApp);
    }

    public String getInstalledVersion() {
        PackageInfo packageInfo;
        try {
            packageInfo = packageManager.getPackageInfo(
                    getAppPackageName(), PackageManager.GET_ACTIVITIES);
        } catch (PackageManager.NameNotFoundException e) {
            //noinspection CallToPrintStackTrace
            e.printStackTrace();
            return null;
        }
        return packageInfo.versionName;
    }
    public int getInstalledVersionCode() {
        PackageInfo packageInfo;
        try {
            packageInfo = packageManager.getPackageInfo(
                    getAppPackageName(), PackageManager.GET_ACTIVITIES);
        } catch (PackageManager.NameNotFoundException e) {
            //noinspection CallToPrintStackTrace
            e.printStackTrace();
            return 0;
        }
        return packageInfo.versionCode;
    }

    /**
     * Stores the latest app version to the datastore and prompts the user to update
     * @param newVersionName Version string of the version to update to
     */
    public void promptIfNewer(String newVersionName) {
        final String installedVersion = getInstalledVersion();
        if (isNewer(newVersionName, installedVersion)) {
            updateAvailable = true;
            if (newVersionName.equals(getIgnoredUpdateTag())) return;
            Log.v(TAG, "New version available!");
            showAppUpdateDialog(installedVersion, newVersionName);
        } else {
            Log.i(TAG, getAppPackageName()+ " is up to date");
            updateAvailable = false;
            // Clear downloaded APKs
            try {
                FileLib.delete(activity.getExternalCacheDir() + "/" + APK_FOLDER);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Updates the app, right here, right now
     * @param newVersionName Version string of the version to update to
     */
    public void updateApp(String newVersionName) {
        final String installedVersion = getInstalledVersion();
        if (isNewer(newVersionName, installedVersion)) {
            Log.i(TAG, "Installing version "+newVersionName+" of "+getAppPackageName());
            downloadPackage(getAppPackage(newVersionName));
        }
    }

    static boolean isNewer(String releaseTag, String installedVersion) {
        String next = normalizeVersion(releaseTag);
        if (next == null || !next.matches("[0-9]+([.][0-9]+)*")) return false;
        if (installedVersion == null) return true; // Optional app not installed yet
        String current = normalizeVersion(installedVersion);
        if (!current.matches("[0-9]+([.][0-9]+)*")) return false;
        String[] a = next.split("[.]");
        String[] b = current.split("[.]");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int diff = new java.math.BigInteger(i < a.length ? a[i] : "0")
                    .compareTo(new java.math.BigInteger(i < b.length ? b[i] : "0"));
            if (diff != 0) return diff > 0;
        }
        return false;
    }

    private static String normalizeVersion(String version) {
        if (version == null) return null;
        String normalized = version.trim();
        if (normalized.length() > 1
                && (normalized.charAt(0) == 'v' || normalized.charAt(0) == 'V')
                && Character.isDigit(normalized.charAt(1))) {
            return normalized.substring(1);
        }
        return normalized;
    }

    /**
     * Checks the latest version of the app
     * @param consumer Called asynchronously with the latest version of the app
     */
    public void checkAppLatestVersion(Consumer<String> consumer) {
        checkAppLatestVersion(consumer, () -> {});
    }

    /** Manual checks report failures separately from a successful check with no update. */
    public void checkAppLatestVersion(Consumer<String> consumer, Runnable failure) {
        if (!BuildConfig.FLAVOR.equals("sideload")) {
            if (consumer != null) consumer.accept(getInstalledVersion());
            return;
        }
        new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            try {
                android.net.TrafficStats.setThreadStatsTag(5);
                java.net.URL url = new java.net.URL(String.format(URL_GITHUB_API_TEMPLATE, getGitRepo()));
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestProperty("User-Agent", "NexusLauncher/" + BuildConfig.VERSION_NAME);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setUseCaches(false);
                int status = conn.getResponseCode();
                if (status != 200) throw new java.io.IOException("HTTP " + status);
                try (java.util.Scanner scanner = new java.util.Scanner(conn.getInputStream(), "UTF-8")) {
                    String json = scanner.useDelimiter("\\A").next();
                    JSONObject release = new JSONObject(json);
                    String tag = release.getString("tag_name");
                    if (this instanceof LauncherUpdater) {
                        var assets = release.optJSONArray("assets");
                        String prefix = "https://github.com/"+getGitRepo()+"/releases/download/";
                        releaseAsset = null;
                        for (int i = 0; assets != null && i < assets.length(); i++) {
                            JSONObject asset = assets.getJSONObject(i);
                            String name = asset.optString("name");
                            String path = asset.optString("browser_download_url");
                            if ((name.equalsIgnoreCase(getAppDownloadName()+".apk") ||
                                    name.equalsIgnoreCase(getAppDownloadName()+"-"+normalizeVersion(tag)+".apk")) &&
                                    path.regionMatches(true,0,prefix,0,prefix.length())) {
                                releaseAsset = path;
                                break;
                            }
                        }
                    }
                    if (consumer != null) activity.runOnUiThread(() -> consumer.accept(tag));
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not check for updates", e);
                activity.runOnUiThread(failure);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "release-check").start();
    }

    public void checkManually(Consumer<Boolean> result, Runnable failure) {
        checkAppLatestVersion(tag -> {
            if (!normalizeVersion(tag).matches("[0-9]+([.][0-9]+)*")) {
                failure.run();
                return;
            }
            updateAvailable = isNewer(tag, getInstalledVersion());
            result.accept(updateAvailable);
        }, failure);
    }

    /**
     * Skips a specific main app update. An update prompt will not be shown for the skipped version.
     * @param versionTag Github release tag of the update to skip
     */
    public void skipAppUpdate(String versionTag) {
        putIgnoredUpdateTag(versionTag);
    }

    /**
     * Stores the ignored update version tag
     */
    protected abstract void putIgnoredUpdateTag(String ignoredUpdateTag);

    /**
     * Gets the ignored update version tag (must be persistent!)
     */
    protected abstract String getIgnoredUpdateTag();
}
