package com.threethan.launcher.activity;

import android.animation.ValueAnimator;
import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import com.threethan.launcher.activity.support.FolderManager;
import com.threethan.launcher.helper.PlatformExt;
import com.threethan.launchercore.Core;
import java.io.*;
import java.security.*;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;

import com.threethan.launcher.activity.dialog.Panel;

public final class SafeSpace extends ContextWrapper {
    private final LauncherActivity owner;
    private Dialog dialog;
    private volatile boolean closed;
    private int request;
    private void runOnUiThread(Runnable task) { owner.runOnUiThread(task); }
    private boolean isFinishing() { return closed || owner.isFinishing(); }
    private boolean isDestroyed() { return owner.isDestroyed(); }
    public boolean unlocked() { return !closed && vault != null && !manage; }
    public void finish() {
        if (closed) return;
        boolean active = unlocked();
        closed = true;
        vault = null;
        if (dialog != null) dialog.dismiss();
        owner.space = null;
        if (active) owner.switchSpace();
    }
    void stop() { if (!picking) finish(); }
    private void show(Dialog next) {
        if (dialog != null) dialog.dismiss();
        dialog = next;
        next.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        next.show();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("private_space", MODE_PRIVATE);
    }
    public static boolean hidden(String id) {
        return id != null && prefs(Core.context()).getStringSet("apps", Collections.emptySet()).contains(id);
    }
    public static void settings(LauncherActivity a) {
        if (a.space == null) new SafeSpace(a,true);
    }

    public static void bind(LauncherActivity a, View gear) {
        gear.setOnTouchListener(new View.OnTouchListener() {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final ValueAnimator hold = ValueAnimator.ofFloat(0,360);
            boolean tracking, fired;
            float sweep;
            final Drawable ring = new Drawable() {
                public void draw(Canvas c) {
                    float inset = a.dp(3);
                    c.drawArc(inset,inset,getBounds().width()-inset,getBounds().height()-inset,-90,sweep,false,paint);
                }
                public void setAlpha(int alpha) { paint.setAlpha(alpha); }
                public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
                public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
            {
                paint.setColor(0xFFABA1FF);
                paint.setStrokeWidth(a.dp(3));
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStyle(Paint.Style.STROKE);
                hold.setDuration(1250);
                hold.addUpdateListener(v -> {
                    sweep = (float)v.getAnimatedValue();
                    ring.invalidateSelf();
                    if (sweep >= 360 && tracking && !fired) {
                        fired = true;
                        gear.getOverlay().remove(ring);
                        if (gear.isShown() && gear.hasWindowFocus() && a.isActive)
                            if (a.space == null) new SafeSpace(a,false);
                    }
                });
            }
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (a.space != null || !prefs(a).contains("check")) return false;
                        tracking = true;
                        fired = false;
                        ring.setBounds(0,0,v.getWidth(),v.getHeight());
                        v.getOverlay().add(ring);
                        hold.start();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (e.getX()>=0 && e.getX()<v.getWidth() && e.getY()>=0 && e.getY()<v.getHeight()) return tracking;
                        break;
                    case MotionEvent.ACTION_UP:
                        if (tracking && !fired) v.performClick();
                        break;
                    case MotionEvent.ACTION_CANCEL: break;
                    default: return tracking;
                }
                boolean handled = tracking;
                tracking = false;
                hold.cancel();
                v.getOverlay().remove(ring);
                return handled;
            }
        });
    }

    private boolean ru, manage, picking, transferring;
    private SafeVault vault;
    private File dir, exporting;
    private SharedPreferences state;
    private static final int ADD = 1, EXPORT = 2;
    private String t(String r, String en) { return ru ? r : en; }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private void status(String text) {
        if (dialog instanceof Panel panel) panel.status(text);
    }
    private SafeSpace(LauncherActivity a,boolean manage) {
        super(a);
        this.owner = a;
        a.space = this;
        this.manage = manage;
        state = prefs(a);
        dir = new File(getNoBackupFilesDir(),"safe");
        dir.mkdirs();
        ru = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ru");
        login();
    }
    private EditText password(String hint) {
        EditText input = new EditText(owner);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xFFB4B4BD);
        input.setHint(hint);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return input;
    }
    private void login() {
        boolean create = !state.contains("check");
        Panel prompt = new Panel(owner,"Safe Mode");
        LinearLayout panel = prompt.list;
        panel.addView(prompt.text(create ? t("Для входа удерживайте шестерёнку. Приложения скрыты только в Nexus Launcher и остаются видны в Quest OS. При удалении лаунчера, очистке данных или потере пароля вы потеряете доступ к файлам.",
                "Hold Settings to enter. Apps remain visible in Quest OS. Uninstalling Nexus, clearing data or forgetting your password loses access to encrypted files.")
                : t("Введите пароль для доступа к закрытому пространству.","Enter your password to unlock the private space."),16,0xFFDEDEEA));
        EditText pass = password(t("Пароль","Password"));
        EditText again = password(t("Повторите пароль","Repeat password"));
        panel.addView(pass);
        if (create) panel.addView(again);
        TextView submit = prompt.button(create ? t("Включить","Enable") : t("Войти","Unlock"),true,() -> {});
        prompt.footer.addView(prompt.button(t("Отмена","Cancel"),false,this::finish));
        prompt.footer.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        prompt.footer.addView(submit);
        prompt.setOnCancelListener(d -> finish());
        submit.setOnClickListener(v -> {
            String pwd = pass.getText().toString();
            if (create && (pwd.length()<6 || !pwd.equals(again.getText().toString()))) {
                status(t("Введите одинаковые пароли от 6 символов","Enter matching passwords of at least 6 characters"));
                return;
            }
            pass.setText("");
            again.setText("");
            submit.setEnabled(false);
            submit.setText(t("Проверка","Checking"));
            work(() -> {
                byte[] salt = new byte[16];
                if (create) new SecureRandom().nextBytes(salt);
                else salt = Base64.decode(state.getString("salt",""),0);
                byte[] key = SafeVault.derive(pwd.toCharArray(),salt);
                byte[] check = MessageDigest.getInstance("SHA-256").digest(key);
                SafeVault next = new SafeVault(key);
                Arrays.fill(key,(byte)0);
                if (create) {
                    synchronized (SafeSpace.class) {
                        if (closed || state.contains("check") || !state.edit().putString("salt",Base64.encodeToString(salt,2))
                                .putString("check",Base64.encodeToString(check,2)).commit()) throw new IOException();
                    }
                } else if (!MessageDigest.isEqual(check, Base64.decode(state.getString("check",""),0))) {
                    return () -> { login(); status(t("Неверный пароль","Wrong password")); };
                }
                return () -> {
                    vault = next;
                    if (create) { finish(); }
                    else if (manage) {
                        dialog.dismiss();
                        menu();
                    } else {
                        dialog.dismiss();
                        owner.switchSpace();
                        if (!state.getBoolean("warned",false)) {
                            Panel note = new Panel(owner,"Safe Mode");
                            note.list.addView(note.text(t("Приложения скрыты только в Nexus Launcher. В Quest OS они остаются видны. Перед удалением лаунчера или очисткой данных верните файлы из Safe Mode. Без пароля восстановить их нельзя.",
                                    "Apps remain visible in Quest OS. Export files before uninstalling Nexus or clearing data. They cannot be recovered without your password."),17,0xFFFFFFFF));
                            note.footer.addView(note.button("OK",true,() -> {
                                state.edit().putBoolean("warned",true).apply();
                                note.dismiss();
                            }));
                            show(note);
                        }
                    }
                };
            });
        });
        show(prompt);
        prompt.getWindow().setLayout(Math.min(dp(480),owner.mainView.getWidth()-dp(20)),Math.min(dp(create ? 390 : 280),owner.mainView.getHeight()-dp(20)));
    }

    private interface Job { Runnable run() throws Exception; }
    private void work(Job job) {
        Core.EXECUTOR.execute(() -> {
            try {
                Runnable done = job.run();
                runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) done.run(); });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    transferring = false;
                    if (vault == null) login();
                    status(t("Операция не выполнена. Исходные данные сохранены.","Operation failed. Original data retained."));
                });
            }
        });
    }

    private File[] files() {
        File[] list = dir.listFiles((d,n) -> n.endsWith(".vault"));
        return list == null ? new File[0] : list;
    }
    public void menu() {
        Panel panel = new Panel(owner,"Safe Mode");
        panel.setOnCancelListener(d -> { if (manage) finish(); });
        panel.list.addView(panel.text(t("В Safe Mode","In Safe Mode"),15,0xFFC9C2FF));
        panel.row(t("Приложения","Apps") + " · " + state.getStringSet("apps",Collections.emptySet()).size(),
                t("Открыть","Open"),this::storedApps);
        panel.row(t("Фото и файлы","Photos and files") + " · " + files().length,
                t("Открыть","Open"),this::storedFiles);
        if (!manage) {
            panel.list.addView(panel.text(t("Добавить в Safe Mode","Add to Safe Mode"),15,0xFFC9C2FF));
            panel.row(t("Приложение","App"),t("Выбрать","Choose"),this::chooseApp);
            panel.row(t("Фото или файл","Photo or file"),t("Выбрать","Choose"),() -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION),ADD));
        }
        if (manage) panel.footer.addView(panel.button(t("Отключить","Disable"),false,this::disable));
        else panel.footer.addView(panel.button(t("Выйти","Lock"),false,this::finish));
        panel.footer.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        panel.footer.addView(panel.button("OK",true,() -> { if (manage) finish(); else panel.dismiss(); }));
        show(panel);
    }

    private Panel collection(String title) {
        Panel panel = new Panel(owner,title);
        panel.footer.addView(panel.button(t("Назад","Back"),false,this::menu));
        panel.setOnCancelListener(d -> menu());
        show(panel);
        return panel;
    }

    private void storedApps() {
        Panel panel = collection(t("Приложения","Apps"));
        Set<String> ids = state.getStringSet("apps",Collections.emptySet());
        if (ids.isEmpty()) panel.status(t("Нет приложений","No apps yet"));
        for (String id : ids) {
            String name = id;
            try { name = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(id,0)).toString(); }
            catch (Exception ignored) {}
            panel.row(name,t("Вернуть","Restore"),() -> confirm(t("Вернуть приложение на главный экран?","Return app to home?"),() -> change(id,false)));
        }
    }

    private void storedFiles() {
        Panel panel = collection(t("Фото и файлы","Photos and files"));
        SafeVault reader = vault;
        work(() -> {
            File[] entries = files();
            Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed());
            Map<File,String> names = new LinkedHashMap<>();
            for (File file : entries) {
                try { names.put(file,reader.name(file)); }
                catch (Exception unreadable) { names.put(file,null); }
            }
            return () -> {
                if (dialog != panel || !panel.isShowing()) return;
                if (names.isEmpty()) panel.status(t("Нет файлов","No files yet"));
                names.forEach((file,name) -> {
                    if (name == null) {
                        panel.list.addView(panel.text(t("Файл повреждён","Unreadable file"),15,0xFFFFAAAA));
                        return;
                    }
                    Runnable export = () -> {
                        exporting = file;
                        pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).putExtra(Intent.EXTRA_TITLE,name),EXPORT);
                    };
                    String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                            name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT));
                    if (mime != null && mime.startsWith("image/")) {
                        panel.row(name,t("Смотреть","View"),() -> preview(panel,file,name,export));
                    } else panel.row(name,t("Вернуть","Export"),export);
                });
            };
        });
    }

    private void preview(Panel style,File file,String name,Runnable export) {
        Dialog viewer = new Dialog(owner,android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout layout = new LinearLayout(owner);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.BLACK);
        ImageView photo = new ImageView(owner);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        layout.addView(photo,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        LinearLayout bar = new LinearLayout(owner);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8),dp(8),dp(8),dp(8));
        bar.addView(style.button(t("Назад","Back"),false,this::storedFiles));
        TextView caption = style.text(name,15,Color.WHITE);
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(2);
        bar.addView(caption,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        bar.addView(style.button(t("Вернуть","Export"),false,export));
        layout.addView(bar);
        viewer.setContentView(layout);
        viewer.setOnCancelListener(d -> storedFiles());
        viewer.setOnDismissListener(d -> photo.setImageDrawable(null));
        show(viewer);
        viewer.getWindow().setLayout(MATCH_PARENT,MATCH_PARENT);
        SafeVault reader = vault;
        work(() -> {
            Bitmap bitmap;
            try {
                bitmap = SafePhoto.decode(reader,file);
            } catch (Exception e) {
                return () -> caption.setText(t("Не удалось открыть фото","Cannot display image"));
            }
            return () -> {
                if (dialog == viewer && viewer.isShowing()) photo.setImageBitmap(bitmap);
                else bitmap.recycle();
            };
        });
    }

    private void confirm(String question, Runnable yes) {
        new AlertDialog.Builder(owner,android.R.style.Theme_Material_Dialog_Alert).setMessage(question)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(d,i) -> yes.run()).show();
    }

    private void disable() {
        if (transferring) return;
        if (dir.listFiles() == null || files().length != 0) {
            status(t("Сначала верните все файлы из раздела «Фото и файлы»","Export all files from Photos and files first"));
            return;
        }
        confirm(t("Отключить пароль и вернуть приложения на главный экран?","Disable password and restore all apps?"),() -> {
            state.edit().clear().apply();
            refreshLauncher();
            finish();
        });
    }

    private void change(String id, boolean add) {
        Set<String> ids = new HashSet<>(state.getStringSet("apps", Collections.emptySet()));
        if (add) ids.add(id); else ids.remove(id);
        state.edit().putStringSet("apps",ids).apply();
        refreshLauncher();
        if (add) menu(); else storedApps();
    }

    private void refreshLauncher() {
        FolderManager.changed();
        LauncherActivity a = LauncherActivity.getForegroundInstance();
        if (a != null) a.refreshPrivateApps();
    }

    private void chooseApp() {
            TreeMap<String,String> apps = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            if (PlatformExt.installedApps == null) { status(t("Список ещё загружается","Still loading apps")); return; }
            for (ApplicationInfo app : new ArrayList<>(PlatformExt.installedApps)) {
                if (app.packageName.equals(getPackageName()) || hidden(app.packageName)) continue;
                String name = app.loadLabel(getPackageManager()).toString();
                if (apps.containsKey(name)) name += " · " + app.packageName;
                apps.put(name,app.packageName);
            }
        Panel picker = new Panel(owner,t("Перенести в Safe Mode","Move to Safe Mode"));
        apps.forEach((name,id) -> picker.row(name,"+",() -> change(id,true)));
        picker.footer.addView(picker.button(t("Назад","Back"),true,this::menu));
        picker.setOnCancelListener(d -> menu());
        show(picker);
    }

    private void pick(Intent intent,int code) {
        if (transferring) return;
        try {
            picking = true;
            request = code;
            owner.safePicker.launch(intent.addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"));
        } catch (Exception e) {
            picking = false;
            status(t("Файловый менеджер недоступен","File picker unavailable"));
        }
    }

    void result(int result,Intent data) {
        int code = request;
        picking = false;
        if (vault == null || result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) return;
        SafeVault session = vault;
        File file = exporting;
        ContentResolver resolver = getContentResolver();
        transferring = true;
        status(null);
        if (code == ADD) work(() -> {
            String name = "File";
            long size = -1;
            try (var cursor = resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    if (!cursor.isNull(0)) name = cursor.getString(0);
                    if (!cursor.isNull(1)) size = cursor.getLong(1);
                }
            }
            File saved;
            try (InputStream input = resolver.openInputStream(uri)) {
                saved = session.store(dir,name,input,size);
            }
            return () -> {
                transferring = false;
                menu();
                confirm(t("Копия зашифрована и проверена. Удалить оригинал? При отмене он останется снаружи.",
                        "Encrypted copy verified. Delete original? Cancel keeps it outside."), () -> {
                    try {
                        if (!saved.exists() || !DocumentsContract.deleteDocument(resolver,uri)) throw new IOException();
                    } catch (Exception e) { status(t("Оригинал остался на месте","Original file still exists")); }
                });
            };
        });
        else if (code == EXPORT && file != null) work(() -> {
            byte[] fingerprint;
            try (OutputStream out = Objects.requireNonNull(resolver.openOutputStream(uri,"wt"))) {
                fingerprint = session.exportFile(file,out);
            }
            try (InputStream check = resolver.openInputStream(uri)) {
                if (!MessageDigest.isEqual(fingerprint,SafeVault.copy(check,null))) throw new IOException();
            }
            return () -> {
                transferring = false;
                confirm(t("Файл восстановлен. Удалить зашифрованную копию?","File restored. Delete encrypted copy?"),() -> {
                    boolean removed = file.delete();
                    storedFiles();
                    if (!removed) status(t("Копия сохранена","Copy retained"));
                });
            };
        });
    }

}
