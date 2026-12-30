package com.altvos;

import android.app.ActivityOptions;
import android.app.NativeActivity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.text.format.DateFormat;
import java.util.Date;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.provider.Settings;

import java.util.LinkedHashMap;
import java.util.Map;

public final class LauncherActivity extends NativeActivity {


    private SetupAssistant setup;
    ProfilePhoto profile;

    public int setupAction(int command) {
        if (command >= 0) {
            setup.state = SetupFlow.WAITING;
            runOnUiThread(() -> setup.action(command));
        }
        return setup.state;
    }

    public String text(String key) { return Language.t(key); }
    public boolean rtl() { return Language.rtl(); }
    public String languageCode() { return Language.current(); }
    public int languageIndex() { return Language.indexOf(Language.preference()); }
    public String[] languageChoices() {
        String[] labels = new String[Language.CODES.length + 1];
        for (int i = 0; i < labels.length; i++) labels[i] = Language.labelAt(i);
        return labels;
    }
    public void previewLanguage(int index) {
        Language.choose(Language.codeAt(index), java.util.Locale.getDefault());
        saveLanguage();
    }
    public void saveLanguage() {
        getPreferences(MODE_PRIVATE).edit().putString("language", Language.preference()).apply();
    }
    public String settingsTitle(String page) {
        if (page == null || page.equals("root")) return Language.t("settings");
        if (page.equals("interval")) return Language.t("settings.screen_off");
        if (page.equals("language")) return Language.t("settings.language");
        if (page.equals("wall")) return Language.t("settings.screensaver_wall");
        if (page.equals("updates")) return Language.t("settings.updates");
        String key = "settings." + page;
        String title = Language.t(key);
        return title.equals(key) ? Language.t("settings") : title;
    }

    final UpdateCenter updates = new UpdateCenter(this);
    Wallpapers walls;
    BrandBackdrops brands;
    public int wallpaperFrame(int current, int w, int h, int art, int soft) {
        return walls.frame(current, w, h, art, soft);
    }
    public int wallpaperChanged() {
        int wall = walls.changed.getAndSet(false) ? 2 : walls.needsFrame() ? 1 : 0;
        if (brands != null && brands.changed.getAndSet(false)) return Math.max(wall, 1);
        return wall;
    }
    // Single JNI call for the 5 s launcher tick (replaces 4 separate calls).
    // Bit 0: wall==1, Bit 1: wall==2, Bit 2: photoChanged, Bit 3: switcherOpen, Bit 4: renameActive.
    public int pollTickStatus() {
        int bits = 0;
        int wall = wallpaperChanged();
        if (wall == 1) bits |= 1;
        else if (wall == 2) bits |= 2;
        if (profile != null && profile.changed()) bits |= 4;
        String req = pendingSwitcherRequest;
        if (req != null && !req.isEmpty()) bits |= 8;
        if (renameOpen || renamePending) bits |= 16;
        return bits;
    }
    public boolean hasBrandBackdrop(String pkg) {
        return brands != null && brands.hasBackdrop(pkg);
    }
    public String[] brandBackdropPackages() {
        return brands == null ? new String[0] : brands.availablePackages();
    }
    public int brandFrame(String pkg, int current, int w, int h, int art, int soft) {
        return brands == null ? 0 : brands.frame(pkg, current, w, h, art, soft);
    }
    private DeviceSettings deviceSettings;

    DeviceSettings settings() {
        if (deviceSettings == null) deviceSettings = new DeviceSettings(this);
        return deviceSettings;
    }

    private final QuickControls quick = new QuickControls(this);

    public DeviceSettings.Row[] settingsRows(String page) {
        if (page.startsWith("panel") || page.startsWith("quick"))
            return quick.rows(Integer.parseInt(page.substring(5)), settings(), page.startsWith("panel"));
        return settings().list(page);
    }

    public void enterWifi() { quick.enterWifi(); }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == SetupAssistant.REQUEST) setup.result();
        if (request == QuickControls.WIFI_PERMISSION) quick.afterPermission();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == Wallpapers.PICK && result == RESULT_OK && data != null) walls.result(data);
        if (request == SetupAssistant.REQUEST) setup.result();
        if (request == ProfilePhoto.CHOOSE) profile.selected(result, data);
        updates.result(request, result);
        if (request == QuickControls.ADD) quick.result(result, data);
    }
    public boolean settingsApply(String action, int direction) { return action.startsWith("q:") ? quick.apply(action.substring(2)) : settings().apply(action, direction); }
    public int settingsFlags() { return settings().flags(); }
    public String settingsCaption(String page) { return settings().caption(page); }

    static final class AppEntry {
        final String packageName;
        final String activityName;
        final String category;
        final String title;
        final ActivityInfo info;
        final long revision;

        AppEntry() {
            packageName = "com.altvos.settings";
            title = Language.t("settings");
            activityName = category = "";
            info = null;
            revision = 0;
        }

        AppEntry(ActivityInfo activity, String category, String title) {
            packageName = activity.packageName;
            activityName = activity.name;
            this.category = category;
            this.title = title;
            this.info = activity;
            revision = new java.io.File(activity.applicationInfo.sourceDir).lastModified();
        }
    }

    // Resolve labels and query both intent categories while NativeActivity
    // loads the renderer. Only the first catalogue may consume this snapshot.
    private volatile java.util.concurrent.FutureTask<AppEntry[]> firstCatalogue;

    public AppEntry[] installedApps() {
        java.util.concurrent.FutureTask<AppEntry[]> first = firstCatalogue;
        if (first != null) {
            firstCatalogue = null;
            try {
                AppEntry[] cached = first.get();
                String settingsTitle = Language.t("settings");
                for (int i = 0; i < cached.length; i++) {
                    if ("com.altvos.settings".equals(cached[i].packageName)
                            && !settingsTitle.equals(cached[i].title)) {
                        cached[i] = new AppEntry();
                        break;
                    }
                }
                return cached;
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException failed) {
                // Retry a transient PackageManager failure on the normal path.
            }
        }
        return queryApps();
    }

    private AppEntry[] queryApps() {
        PackageManager manager = getPackageManager();
        Map<String, AppEntry> apps = new LinkedHashMap<>();
        collectApps(manager, Intent.CATEGORY_LEANBACK_LAUNCHER, apps);
        collectApps(manager, Intent.CATEGORY_LAUNCHER, apps);
        apps.put("com.altvos.settings", new AppEntry());
        AppEntry[] list = apps.values().toArray(new AppEntry[0]);
        if (brands != null) brands.syncInstalled(list);
        return list;
    }

    private void collectApps(PackageManager manager, String category, Map<String, AppEntry> apps) {
        Intent filter = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo resolved : manager.queryIntentActivities(filter, 0)) {
            ActivityInfo activity = resolved.activityInfo;
            if (activity == null || !activity.exported || !activity.enabled
                    || getPackageName().equals(activity.packageName) || apps.containsKey(activity.packageName)) {
                continue;
            }
            if (activity.permission != null
                    && manager.checkPermission(activity.permission, getPackageName()) != PackageManager.PERMISSION_GRANTED) {
                continue;
            }

            CharSequence label = resolved.loadLabel(manager);
            String title = label == null ? activity.packageName : label.toString();
            apps.put(activity.packageName, new AppEntry(activity, category, title));
        }
    }

    public int[] loadIcon(AppEntry entry, int size) {
        try {
            PackageManager manager = getPackageManager();
            ActivityInfo info = entry.info;
            Drawable icon = info.loadBanner(manager);
            if (icon == null) icon = info.applicationInfo.loadBanner(manager);
            if (icon == null) icon = info.loadIcon(manager);
            return readIcon(icon, size);
        } catch (RuntimeException unavailable) {
            return new int[0];
        }
    }

    private static int[] readIcon(Drawable icon, int size) {
        if (icon == null) {
            return new int[0];
        }
        boolean wide = icon.getIntrinsicWidth() > 1.4 * icon.getIntrinsicHeight();
        int height = wide ? size * 9 / 8 : size;
        int width = wide ? height * 5 / 3 : size;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int inset = wide ? (width - size * 2) / 2 : 0;
        icon.setBounds(inset, 0, width - inset, height);
        icon.draw(new Canvas(bitmap));
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        bitmap.recycle();
        return pixels;
    }

    public boolean openApp(String packageName, String activityName, String category) {
        return openAppInternal(packageName, activityName, category, false);
    }

    public boolean openAppFromSwitcher(String packageName, String activityName, String category) {
        return openAppInternal(packageName, activityName, category, true);
    }

    private boolean openAppInternal(
            String packageName,
            String activityName,
            String category,
            boolean fromSwitcher) {
        mainHandler.removeCallbacks(markHomeActiveTask);
        if (brands != null) brands.cacheForReturn(packageName);
        AppSwitcherStore.recordLaunch(this, packageName, fromSwitcher);
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .setClassName(packageName, activityName)
                .addCategory(category)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            ActivityOptions transition = ActivityOptions.makeCustomAnimation(
                    this, R.anim.app_enter, R.anim.launcher_hold);
            getApplicationContext().startActivity(intent, transition.toBundle());
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    public String clockText() {
        return DateFormat.getTimeFormat(this).format(new Date());
    }

    public String network() {
        try {
            android.net.wifi.WifiManager wifi = getApplicationContext()
                    .getSystemService(android.net.wifi.WifiManager.class);
            if (wifi == null || !wifi.isWifiEnabled()) return "";
            String name = wifi.getConnectionInfo().getSSID();
            if (name == null || "<unknown ssid>".equals(name)) return "";
            return name.replace("\"", "");
        } catch (RuntimeException unavailable) { return ""; }
    }

    private final java.util.concurrent.atomic.AtomicBoolean entrance = new java.util.concurrent.atomic.AtomicBoolean(true);
    private final BroadcastReceiver sleepReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            entrance.set(true);
        }
    };

    @Override protected void onCreate(android.os.Bundle state) {
        // The launcher canvas has no editor. Text entry uses separate dialog windows.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        Language.load(getPreferences(MODE_PRIVATE).getString("language", Language.AUTO), java.util.Locale.getDefault());
        walls = new Wallpapers(this);
        brands = new BrandBackdrops(this);
        profile = new ProfilePhoto(this);
        setup = new SetupAssistant(this);
        firstCatalogue = new java.util.concurrent.FutureTask<>(this::queryApps);
        new Thread(firstCatalogue, "altvos-catalogue").start();
        super.onCreate(state);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_DREAMING_STARTED);
        registerReceiver(sleepReceiver, filter);
        AppSwitcherStore.refreshUsageStatsAsync(this, true);
        handleSwitcherIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSwitcherIntent(intent);
    }

    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile boolean activityResumed = false;
    private volatile String pendingSwitcherRequest = "";
    private volatile boolean switcherActive = false;
    private long lastSwitcherRequestUptimeMs = 0L;
    private final Runnable markHomeActiveTask = () -> {
        if (!switcherActive && hasWindowFocus()
                && (pendingSwitcherRequest == null || pendingSwitcherRequest.isEmpty())) {
            PowerMenuService.noteHomeInteraction();
            AppSwitcherStore.recordHomeActive(this);
        }
    };

    public void setSwitcherActive(boolean active) {
        switcherActive = active;
        if (active) {
            mainHandler.removeCallbacks(markHomeActiveTask);
        }
    }

    public void noteHomeActive() {
        PowerMenuService.noteHomeInteraction();
        AppSwitcherStore.recordHomeActive(this);
    }

    boolean requestOpenSwitcher(String trigger, String fromPackage) {
        mainHandler.removeCallbacks(markHomeActiveTask);
        String safeTrigger = (trigger == null || trigger.isEmpty()) ? "intent" : trigger;
        long now = android.os.SystemClock.uptimeMillis();
        if (AppSwitcherPolicy.shouldIgnoreDuplicateSwitcherRequest(
                safeTrigger, switcherActive, lastSwitcherRequestUptimeMs, now)) {
            return false;
        }
        lastSwitcherRequestUptimeMs = now;
        String safeFrom = fromPackage == null ? "" : fromPackage;
        pendingSwitcherRequest = safeTrigger + "\t" + safeFrom;
        return true;
    }

    public String takeSwitcherOpen() {
        String req = pendingSwitcherRequest;
        if (req == null || req.isEmpty()) return "";
        pendingSwitcherRequest = "";
        return req;
    }

    public String[] switcherRecentPackages() {
        java.util.List<String> list = AppSwitcherStore.queryRecentEntries(this, 16);
        return list.toArray(new String[0]);
    }

    public int switcherPreviewRevision() {
        return AppSwitcherStore.previewRevision();
    }

    public String switcherLastUpdatedPreview() {
        return AppSwitcherStore.lastUpdatedPreviewPackage();
    }

    public int loadSwitcherPreview(String pkg, int width, int height, java.nio.ByteBuffer out) {
        return AppSwitcherStore.copyPreviewRgb565(this, brands, pkg, width, height, out);
    }

    public void saveHomeSnapshot(int width, int height, byte[] rgb565) {
        AppSwitcherStore.saveHomeSnapshotRgb565(this, width, height, rgb565);
    }

    public void dismissSwitcherApp(String pkg) {
        AppSwitcherStore.dismiss(this, pkg);
    }

    private void handleSwitcherIntent(Intent intent) {
        if (intent == null || !AppSwitcherPolicy.ACTION_OPEN_APP_SWITCHER.equals(intent.getAction())) {
            return;
        }
        String trigger = intent.getStringExtra(AppSwitcherPolicy.EXTRA_TRIGGER);
        boolean hasFromExtra = intent.hasExtra(AppSwitcherPolicy.EXTRA_FROM_PACKAGE);
        String explicitFrom = intent.getStringExtra(AppSwitcherPolicy.EXTRA_FROM_PACKAGE);
        boolean usageGranted = AppSwitcherStore.hasUsageAccess(this);
        java.util.List<String> recent = AppSwitcherStore.queryRecentEntries(this, 10);
        String fromPackage = AppSwitcherPolicy.resolveIntentFromPackage(
                getPackageName(),
                hasFromExtra,
                explicitFrom,
                activityResumed,
                recent,
                PowerMenuService.lastForegroundApp());
        boolean queued = requestOpenSwitcher(trigger, fromPackage);
        if (queued && fromPackage.isEmpty()) {
            AppSwitcherStore.recordHomeActive(this);
            recent = AppSwitcherStore.queryRecentEntries(this, 10);
        }
        StringBuilder cached = new StringBuilder();
        for (int i = 0; i < recent.size(); i++) {
            String entry = recent.get(i);
            boolean isHome = AppSwitcherPolicy.HOME_KEY.equals(entry);
            java.io.File preview = AppSwitcherStore.previewFile(
                    this, isHome ? AppSwitcherPolicy.HOME_TOKEN : entry);
            if (i > 0) cached.append(',');
            cached.append(isHome ? "HOME" : entry)
                    .append(preview != null && preview.isFile() ? "[img]" : "[none]");
        }
        android.util.Log.i(AppSwitcherStore.TAG, "LauncherActivity switcher_open trigger="
                + (trigger == null ? "intent" : trigger)
                + " from=" + fromPackage
                + " queued=" + queued
                + " usageAccess=" + usageGranted
                + " recent=" + cached);
    }

    public boolean takeEntrance() {
        return getSystemService(android.os.PowerManager.class).isInteractive()
                && entrance.getAndSet(false);
    }

    public String dateText() {
        return new java.text.SimpleDateFormat("d MMMM", Language.locale()).format(new Date());
    }

    public String connection() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = manager.getNetworkCapabilities(manager.getActiveNetwork());
        if (caps == null) return Language.t("no_network");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
        String ssid = network();
        return ssid.isEmpty() ? Language.t("online") : ssid;
    }

    public boolean hasParentalControls() {
        return new Intent("android.settings.PARENTAL_CONTROLS").resolveActivity(getPackageManager()) != null;
    }

    public boolean control(int index) {
        try {
            switch (index) {
                case 2: return settings().apply(DeviceSettings.W2 ? Settings.ACTION_SYNC_SETTINGS : "android.settings.USER_SETTINGS", 0);
                case 3:
                    if (!PowerMenuService.showMenu()) {
                        runOnUiThread(() -> new android.app.AlertDialog.Builder(this)
                                .setTitle(Language.t("power.title"))
                                .setMessage(Language.t("power.message"))
                                .setNegativeButton(Language.t("dialog.cancel"), null)
                                .setPositiveButton(Language.t("power.open"), (dialog, button) ->
                                        settings().apply(Settings.ACTION_ACCESSIBILITY_SETTINGS, 0))
                                .show());
                    }
                    return true;
                case 4: return settings().apply(Settings.ACTION_WIFI_SETTINGS, 0);
                case 5: return settings().apply("android.settings.ZEN_MODE_SETTINGS", 0);
                case 6: return settings().apply(Settings.ACTION_SOUND_SETTINGS, 0);
                case 8: return settings().apply(Settings.ACTION_BLUETOOTH_SETTINGS, 0);
                case 9: return settings().apply(Settings.ACTION_ACCESSIBILITY_SETTINGS, 0);
                case 10: return settings().apply(hasParentalControls() ?
                        "android.settings.PARENTAL_CONTROLS" : Settings.ACTION_SECURITY_SETTINGS, 0);
                case 11:
                    Intent search = new Intent(android.app.SearchManager.INTENT_ACTION_GLOBAL_SEARCH);
                    if (DeviceSettings.W2) {
                        Intent alternative = new Intent(search).setPackage("com.ugoos.suggestions");
                        if (alternative.resolveActivity(getPackageManager()) != null) search = alternative;
                    }
                    startActivity(search);
                    return true;
                default: return false;
            }
        } catch (RuntimeException unavailable) { return false; }
    }

    public int[] profilePhoto() {
        return profile.pixels();
    }

    public boolean photoChanged() {
        return profile.changed();
    }

    public String order() {
        return getPreferences(MODE_PRIVATE).getString("order", "");
    }

    public void saveOrder(String value) {
        if (!order().equals(value)) getPreferences(MODE_PRIVATE).edit().putString("order", value).apply();
    }

    private volatile long renameFolderId = -1;
    private volatile String renamedFolderName = "";
    private volatile boolean renamePending = false;
    private volatile boolean renameOpen = false;

    public void promptRenameFolder(long folderId, String currentName) {
        renameOpen = true;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                renameOpen = false;
                return;
            }
            android.widget.EditText text = new android.widget.EditText(this);
            text.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            text.setSaveEnabled(false);
            text.setSingleLine(true);
            text.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            if (currentName != null) {
                text.setText(currentName);
                text.selectAll();
            }
            Runnable hideKeyboard = () -> {
                if (text.getWindowToken() != null) {
                    android.view.inputmethod.InputMethodManager imm =
                            getSystemService(android.view.inputmethod.InputMethodManager.class);
                    if (imm != null) imm.hideSoftInputFromWindow(text.getWindowToken(), 0);
                }
            };
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                    .setTitle(Language.t("menu.rename_folder"))
                    .setView(text)
                    .setNegativeButton(Language.t("dialog.cancel"), (d, which) -> hideKeyboard.run())
                    .setPositiveButton(Language.t("menu.done_editing"), (d, which) -> {
                        hideKeyboard.run();
                        String value = text.getText().toString().replace('\t', ' ')
                                .replace('\n', ' ').replace('\r', ' ').trim();
                        if (!value.isEmpty()) {
                            renameFolderId = folderId;
                            renamedFolderName = value;
                            renamePending = true;
                        }
                    })
                    .setOnDismissListener(d -> {
                        hideKeyboard.run();
                        renameOpen = false;
                    })
                    .show();
            text.setOnEditorActionListener((v, action, key) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                return true;
            });
            text.requestFocus();
            if (dialog.getWindow() != null) {
                dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
        });
    }

    public String takeRenamedFolder() {
        if (!renamePending) return "";
        renamePending = false;
        return renameFolderId + "\t" + renamedFolderName;
    }

    public boolean renameActive() {
        return renameOpen || renamePending;
    }

    private final Shelf shelf = new Shelf();

    static final String TV_LISTINGS = "android.permission.READ_TV_LISTINGS";
    private static final int REQUEST_LISTINGS = 42;

    // Called by the native event loop. Only show a prompt after an explicit Up press.
    public void prepareShelf(String packages) {
        if (checkSelfPermission(TV_LISTINGS) == PackageManager.PERMISSION_GRANTED)
            shelf.prepare(this, packages);
    }

    public synchronized boolean requestShelf(String pkg, long epoch, boolean haveModel, boolean force) {
        shelfEpoch = epoch;
        boolean allowed = checkSelfPermission(TV_LISTINGS) == PackageManager.PERMISSION_GRANTED;
        shelf.request(getContentResolver(), allowed ? pkg : "", haveModel, force);
        return !allowed && !pkg.isEmpty()
                && !getPreferences(MODE_PRIVATE).getBoolean("listingsAsked", false);
    }

    public void enableShelf() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            getPreferences(MODE_PRIVATE).edit().putBoolean("listingsAsked", true).apply();
            requestPermissions(new String[]{TV_LISTINGS}, REQUEST_LISTINGS);
        });
    }

    private long shelfEpoch;

    // An obsolete image job must never consume the next selection's pixel buffers.
    public synchronized Shelf.Card[] shelfCards(long epoch) {
        if (epoch != shelfEpoch) return null;
        if (checkSelfPermission(TV_LISTINGS) != PackageManager.PERMISSION_GRANTED) return new Shelf.Card[0];
        return shelf.cards();
    }

    private long neighborId;

    public synchronized void requestNeighbor(String path, long id) {
        neighborId = id;
        shelf.requestNeighbor(getContentResolver(), path);
    }

    public synchronized Shelf.Artwork takeNeighbor(long id) {
        if (id != neighborId) return null;
        return shelf.takeNeighbor();
    }

    public boolean openCard(String pkg, String link) {
        try {
            Intent intent = Shelf.cardIntent(link, pkg);
            if (intent == null) return false;
            startActivity(intent);
            return true;
        } catch (Exception unavailable) { return false; }
    }

    private volatile boolean enterAnimationComplete = false;
    private volatile boolean windowFocused = false;

    public int returnRevealState() {
        return (windowFocused ? 1 : 0) | (enterAnimationComplete ? 2 : 0);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        windowFocused = hasFocus;
    }

    @Override public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        enterAnimationComplete = true;
    }

    private final Preview preview = new Preview(this);
    public int previewFrame(int id, String path, boolean sound, boolean hold, float[] transform) {
        return preview.frame(id,path,sound,hold,transform);
    }
    public void stopPreview() { preview.stop(); }
    @Override protected void onPause() {
        activityResumed = false;
        mainHandler.removeCallbacks(markHomeActiveTask);
        enterAnimationComplete = false;
        windowFocused = false;
        walls.pause(true); brands.pause(true); updates.pause(); preview.pause(true);
        super.onPause();
    }
    @Override protected void onResume() {
        enterAnimationComplete = false;
        windowFocused = hasWindowFocus();
        walls.pause(false);
        brands.pause(false);
        Language.refresh(java.util.Locale.getDefault());
        super.onResume();
        activityResumed = true;
        preview.pause(false);
        profile.resume();
        AppSwitcherStore.refreshUsageStatsAsync(this, false);
        mainHandler.removeCallbacks(markHomeActiveTask);
        if (!switcherActive && (pendingSwitcherRequest == null || pendingSwitcherRequest.isEmpty())) {
            mainHandler.postDelayed(markHomeActiveTask, 520L);
        }
        if (setup.state == SetupFlow.CLOSED) updates.resume();
    }

    @Override protected void onStop() {
        shelf.background();
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) shelf.trim();
    }

    @Override protected void onDestroy() {
        profile.close();
        walls.close();
        brands.close();
        updates.destroy();
        preview.destroy();
        unregisterReceiver(sleepReceiver);
        shelf.close();
        super.onDestroy();
    }
}
