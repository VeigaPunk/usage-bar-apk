package io.github.veigapunk.usagebar;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.File;
import java.util.Collections;

/** Finds a QR code in a camera photo. */
final class QrPhoto {
    private QrPhoto() {}

    static String read(File file) {
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), size);
        int longest = Math.max(size.outWidth, size.outHeight);
        if (longest <= 0) return null;
        // Moiré from a screen often reads better at another scale.
        for (int target : new int[] {1600, 1000, 2600}) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, longest / target)));
            Bitmap raw = BitmapFactory.decodeFile(file.getPath(), o);
            if (raw == null) return null;
            float scale = Math.min(1f, (float) target / Math.max(raw.getWidth(), raw.getHeight()));
            Bitmap b = scale < 1 ? Bitmap.createScaledBitmap(raw, Math.round(raw.getWidth() * scale), Math.round(raw.getHeight() * scale), true) : raw;
            int w = b.getWidth(), h = b.getHeight();
            int[] pixels = new int[w * h];
            b.getPixels(pixels, 0, w, 0, 0, w, h);
            raw.recycle();
            if (b != raw) b.recycle();
            LuminanceSource light = new RGBLuminanceSource(w, h, pixels);
            String text = decode(light);
            // Terminals with a dark theme may print the code inverted.
            if (text == null) text = decode(light.invert());
            if (text != null) return text;
        }
        return null;
    }

    static String decode(LuminanceSource light) {
        try {
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(light)),
                Collections.singletonMap(DecodeHintType.TRY_HARDER, true)).getText();
        } catch (ReaderException e) {
            return null;
        }
    }
}
