package com.threethan.launcher.activity.dialog;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.view.*;
import android.widget.*;
import com.threethan.launchercore.Core;
import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;

public final class Toolkit {
    private static SharedPreferences prefs(Activity a) {
        return a.getSharedPreferences("toolkit", Context.MODE_PRIVATE);
    }

    private static Dialog current;
    public static boolean offer(Activity a) {
        if (current != null && current.isShowing()) return true;
        try {
            var info = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            String version = info.versionName + "/" + info.lastUpdateTime;
            if (prefs(a).getBoolean("skip", false) || version.equals(prefs(a).getString("install",""))) return false;
            new Toolkit(a,version);
            return true;
        } catch (Exception e) {
            android.util.Log.w("Toolkit","Offer not displayed",e);
            return false;
        }
    }

    public static void show(Activity a) { new Toolkit(a,null); }

    private final Activity a;
    private final Panel panel;
    private final boolean ru;
    private Toolkit(Activity a,String version) {
        this.a = a;
        ru = a.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ru");
        panel = new Panel(a,"Toolkit");
        if (version != null)
            label(ru ? "Скачать приложения можно и позже в разделе «Настройки → Общие → Toolkit»."
                : "You can also download these apps later in Settings → General → Toolkit.", false);
        label(ru ? "Магазины и обновления" : "Stores and updates",true);
        app("com.aurora.store", "Aurora Store", "aurora", null);
        app("org.fdroid.fdroid", "F-Droid", "https://f-droid.org/F-Droid.apk", null);
        app("dev.imranr.obtainium", "Obtainium", "ImranR98/Obtainium", "app-arm64-v8a-release.apk");
        label(ru ? "Виртуальная реальность" : "Virtual reality", true);
        app("alvr.client.stable", "ALVR", "alvr-org/ALVR", "alvr_client_android.apk");
        app("com.igalia.wolvic", "Wolvic", "Igalia/wolvic", "oculusvr-arm64-gecko-generic-release.apk");
        label(ru ? "Файлы и система" : "Files and system", true);
        app("bin.mt.plus", "MT Manager", "mt", null);
        app("moe.shizuku.privileged.api", "Shizuku", "RikkaApps/Shizuku", "shizuku-");
        app("com.draco.ladb", ru ? "LADB · неофициальная сборка" : "LADB · community build",
                "https://github.com/Cantue35/LADB-builds/releases/download/v2.6-20260829132615/LADB-2.6.apk", null);
        label(ru ? "Для опытных пользователей" : "Advanced tools",true);
        app("com.lumi.singularity", "Singularity · Lumince", "Lumince/singularity", "Singularity.apk");
        app("t1ramisu.app", "Tiramisu · justbytee", "justbytee/tiramisu", "tiramisu.apk");
        app("com.sukisu.nova", "SukiSU Nova", "SukiSU-Nova/SukiSU-Nova", "arm64-v8a-release.apk");
        if (version != null) {
            CheckBox skip = new CheckBox(a);
            skip.setText(ru ? "Не показывать снова" : "Don't show again");
            skip.setTextColor(0xFFE6E6F0);
            skip.setOnCheckedChangeListener((b,on) -> prefs(a).edit().putBoolean("skip",on).apply());
            panel.footer.addView(skip,new LinearLayout.LayoutParams(0,-2,1));
        } else panel.footer.addView(new View(a), new LinearLayout.LayoutParams(0,1,1));
        panel.footer.addView(panel.button("OK",true,panel::dismiss));
        BroadcastReceiver packages = new BroadcastReceiver() {
            @Override public void onReceive(Context context,Intent intent) {
                if (intent.getData() == null) return;
                String id = intent.getData().getSchemeSpecificPart();
                TextView b = buttons.get(id);
                if (b == null) return;
                if (!installed(id,b)) {
                    b.setTextColor(0xFFFFFFFF);
                    b.setText(ru ? "Установить" : "Install");
                    b.setEnabled(true);
                }
            }
        };
        IntentFilter changes = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        changes.addAction(Intent.ACTION_PACKAGE_REMOVED);
        changes.addDataScheme("package");
        panel.setOnDismissListener(d -> {
            a.unregisterReceiver(packages);
            if (current == panel) current = null;
            if (version != null) prefs(a).edit().putString("install",version).apply();
        });
        panel.show();
        if (android.os.Build.VERSION.SDK_INT >= 33)
            a.registerReceiver(packages,changes,Context.RECEIVER_NOT_EXPORTED);
        else a.registerReceiver(packages,changes);
        panel.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
            if (focused) buttons.forEach(this::installed);
        });
        current = panel;
    }

    private void label(String title,boolean section) {
        TextView t = panel.text(title,section ? 14 : 15,section ? 0xFFC6BBFF : 0xFFCECED9);
        if (section) t.setPadding(panel.dp(6),panel.dp(17),0,panel.dp(8));
        panel.list.addView(t);
    }

    private final Map<String,TextView> buttons = new HashMap<>();

    private boolean installed(String id,TextView button) {
        try {
            a.getPackageManager().getPackageInfo(id,0);
            button.setEnabled(false);
            button.setText(ru ? "Установлено" : "Installed");
            button.setTextColor(0xFFA8E9CC);
            return true;
        } catch (PackageManager.NameNotFoundException missing) {
            return false;
        }
    }

    private void app(String id,String name,String source,String match) {
        if (com.threethan.launcher.activity.SafeSpace.hidden(id)) return;
        String action = ru ? "Установить" : "Install";
        TextView b = panel.row(name,action,() -> {});
        buttons.put(id,b);
        installed(id,b);
        b.setOnClickListener(v -> {
            if (installed(id,b)) return;
            b.setEnabled(false);
            b.setText(ru ? "Загрузка" : "Loading");
            Core.EXECUTOR.execute(() -> {
                try {
                    String url = source;
                    // Pin the reviewed third-party LADB release instead of following arbitrary new builds.
                    String digest = "com.draco.ladb".equals(id)
                            ? "sha256:8da7339f5ad1936dc71a36190511c8d77bf7472784686103717c55c87c75c41f" : null;
                    if (match != null) {
                        JSONObject asset = latest(source,match);
                        url = asset.getString("browser_download_url");
                        digest = asset.optString("digest","");
                    }
                    else if ("aurora".equals(source)) {
                        int code = new JSONObject(read("https://f-droid.org/api/v1/packages/com.aurora.store"))
                                .getInt("suggestedVersionCode");
                        url = "https://f-droid.org/repo/com.aurora.store_"+code+".apk";
                    } else if ("mt".equals(source)) {
                        var mt = java.util.regex.Pattern.compile("https://pan\\.mt2\\.cn/apk/[0-9]+(?=\")")
                                .matcher(read("https://mt.cc/download/"));
                        if (!mt.find()) throw new IOException();
                        url = mt.group();
                    }
                    File file = download(url,b,digest,id);
                    a.runOnUiThread(() -> {
                        if (!panel.isShowing() || installed(id,b)) return;
                        b.setEnabled(true);
                        b.setText(action);
                        Runnable install = () -> {
                            if (!installed(id,b)) new com.threethan.launcher.updater.RemotePackageUpdater(a).installApk(file);
                        };
                        b.setOnClickListener(x -> install.run());
                        if (b.hasWindowFocus()) install.run();
                    });
                } catch (Exception ex) {
                    android.util.Log.w("Toolkit","Download failed for "+name,ex);
                    a.runOnUiThread(() -> {
                        b.setEnabled(true);
                        b.setText(ru ? "Повторить" : "Retry");
                        installed(id,b);
                    });
                }
            });
        });
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent","NexusLauncher-Toolkit");
        return c;
    }

    private static String read(String url) throws IOException {
        HttpURLConnection c = connect(url);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
            StringBuilder data = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                data.append(line);
                if (data.length()>4000000) throw new IOException();
            }
            return data.toString();
        } finally { c.disconnect(); }
    }

    private File download(String url,TextView b,String digest,String expectedPackage) throws Exception {
        HttpURLConnection c = connect(url);
        File dir = new File(Objects.requireNonNull(a.getCacheDir()),"toolkit");
        dir.mkdirs();
        File[] stale = dir.listFiles((d,n) -> n.endsWith(".apk"));
        if (stale != null) for (File old : stale)
            if (old.lastModified() < System.currentTimeMillis()-86400000L) old.delete();
        var sha = java.security.MessageDigest.getInstance("SHA-256");
        File apk = File.createTempFile("app-",".apk",dir);
        try {
            try (InputStream input = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                if (!"https".equals(c.getURL().getProtocol())) throw new IOException();
                byte[] buffer = new byte[65536];
                long total = 0, size = c.getContentLengthLong(), last = -1;
                int n;
                while ((n=input.read(buffer))!=-1) {
                    total += n;
                    if (total>512L*1024*1024) throw new IOException();
                    sha.update(buffer,0,n);
                    out.write(buffer,0,n);
                    long progress = size>0 ? total*100/size : total/1048576;
                    if (last!=progress) {
                        last = progress;
                        b.post(() -> { if (!b.isEnabled()) b.setText(progress+(size>0 ? "%" : " MB")); });
                    }
                }
                if (size>0 && total!=size) throw new IOException();
            }
            if (digest != null && digest.startsWith("sha256:")) {
                String actual = String.format(Locale.ROOT,"%064x",new java.math.BigInteger(1,sha.digest()));
                if (!actual.equalsIgnoreCase(digest.substring(7))) throw new IOException("Checksum mismatch");
            }
            var info = a.getPackageManager().getPackageArchiveInfo(apk.getPath(),android.content.pm.PackageManager.GET_SIGNATURES);
            if (info==null || info.signatures==null || info.signatures.length==0 ||
                    !expectedPackage.equals(info.packageName)) throw new IOException();
            return apk;
        } catch (Exception e) {
            apk.delete();
            throw new IOException(e);
        } finally { c.disconnect(); }
    }

    private static JSONObject latest(String repo,String match) throws Exception {
        String base = "https://github.com/" + repo + "/releases/download/";
        JSONArray files = new JSONObject(read("https://api.github.com/repos/"+repo+"/releases/latest")).getJSONArray("assets");
        for (int i=0; i<files.length(); i++) {
            JSONObject asset = files.getJSONObject(i);
            String name = asset.getString("name");
            String url = asset.getString("browser_download_url");
            if (name.contains(match) && name.endsWith(".apk") &&
                    url.regionMatches(true,0,base,0,base.length())) return asset;
        }
        throw new IOException("No compatible APK");
    }
}
