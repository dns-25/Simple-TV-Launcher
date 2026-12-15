package com.simpletvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class FilePickerApps {
    static final class App {
        final String label;
        final String packageName;
        final String action;

        App(String label, String packageName, String action) {
            this.label = label;
            this.packageName = packageName;
            this.action = action;
        }
    }

    private FilePickerApps() {}

    static List<App> find(Activity activity, String mimeType) {
        return find(activity, mimeType, Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT);
    }

    static List<App> findForCreate(Activity activity, String mimeType) {
        return find(activity, mimeType, Intent.ACTION_CREATE_DOCUMENT);
    }

    private static List<App> find(Activity activity, String mimeType, String... actions) {
        PackageManager pm = activity.getPackageManager();
        Map<String, App> byPackage = new LinkedHashMap<>();
        for (String action : actions) {
            Intent intent = fileIntent(action, mimeType);
            for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                if (info.activityInfo == null || activity.getPackageName().equals(info.activityInfo.packageName)) continue;
                String packageName = info.activityInfo.packageName;
                if (byPackage.containsKey(packageName)) continue;
                CharSequence label = info.loadLabel(pm);
                byPackage.put(packageName, new App(label == null ? packageName : label.toString(), packageName, action));
            }
        }
        List<App> result = new ArrayList<>(byPackage.values());
        final Collator collator = Collator.getInstance();
        Collections.sort(result, (a, b) -> collator.compare(a.label, b.label));
        return result;
    }

    static Intent intent(App app, String mimeType) {
        return fileIntent(app.action, mimeType).setPackage(app.packageName);
    }

    static Intent createIntent(App app, String mimeType, String fileName) {
        return fileIntent(app.action, mimeType).setPackage(app.packageName).putExtra(Intent.EXTRA_TITLE, fileName);
    }

    private static Intent fileIntent(String action, String mimeType) {
        return new Intent(action).setType(mimeType).addCategory(Intent.CATEGORY_OPENABLE);
    }
}
