package io.github.veigapunk.usagebar;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** Lends the camera app one file to put the pairing photo in; it is deleted once read. */
public final class PhotoProvider extends ContentProvider {
    static File file(Context c) {
        return new File(c.getCacheDir(), "pair.jpg");
    }

    static Uri fresh(Context c) {
        delete(c);
        return Uri.parse("content://" + c.getPackageName() + ".photo/pair.jpg");
    }

    static void delete(Context c) {
        // A leftover photo would hold the access token.
        file(c).delete();
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"/pair.jpg".equals(uri.getPath())) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.parseMode(mode));
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
