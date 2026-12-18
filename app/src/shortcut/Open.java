package com.zkwz.shortcut;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

public final class Open extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            Bundle shortcut = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA).metaData;
            startActivity(new Intent(Intent.ACTION_VIEW)
                .setClassName(shortcut.getString("hostPackage"), "com.zkwz.spatialstudio.platform.ShortcutOpenActivity")
                .putExtra(Intent.EXTRA_SHORTCUT_ID, shortcut.getString("desktop")));
        } catch (ActivityNotFoundException | PackageManager.NameNotFoundException missing) {
            android.widget.Toast.makeText(this, java.util.Locale.getDefault().getLanguage().equals("zh")
                ? "请先安装空间工作台" : "Install SpatialStudio first", android.widget.Toast.LENGTH_SHORT).show();
        } finally {
            finish();
        }
    }
}
