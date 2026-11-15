package com.yaad.notes;

import android.content.Context;

final class BuildConfigCompat {
    static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.0";
        }
    }
}
