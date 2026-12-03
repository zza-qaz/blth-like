package com.blth.like;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

/** 配置通道：B站 进程 query 这里 */
public class LikeProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        ConfigStore.Config c = ConfigStore.loadLocal(getContext());
        if ("load".equals(method) || "ping".equals(method)) {
            out.putString(ConfigStore.COL_JSON, c.toJson());
        } else if ("log".equals(method) && extras != null) {
            String line = extras.getString("line");
            if (line != null) ConfigStore.appendLog(getContext(), line);
            out.putString("capture", ConfigStore.readLog(getContext()));
        } else if ("readlog".equals(method)) {
            out.putString("capture", ConfigStore.readLog(getContext()));
        } else if ("clearlog".equals(method)) {
            ConfigStore.clearLog(getContext());
        } else if ("alive".equals(method)) {
            ConfigStore.Config a = ConfigStore.loadLocal(getContext());
            a.alive = System.currentTimeMillis();
            ConfigStore.saveLocal(getContext(), a);
            out.putString(ConfigStore.COL_JSON, a.toJson());
        } else if ("save".equals(method) && extras != null) {
            String json = extras.getString(ConfigStore.COL_JSON);
            if (json != null) {
                ConfigStore.saveLocal(getContext(), ConfigStore.Config.fromJson(json));
            }
            out.putString(ConfigStore.COL_JSON, ConfigStore.loadLocal(getContext()).toJson());
        }
        return out;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cur = new MatrixCursor(new String[]{ConfigStore.COL_JSON});
        cur.addRow(new Object[]{ConfigStore.loadLocal(getContext()).toJson()});
        return cur;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/blth.like";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
